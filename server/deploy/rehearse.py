"""Unprivileged smoke test. All writes below the temporary staging directory."""
import io, hashlib, json, os, socket, subprocess, sys, tarfile, time
from pathlib import Path
src=Path(__file__).resolve().parent
sys.path.insert(0,str(src))
import netscan_admin as mod
def require(ok, msg):
    if not ok: raise RuntimeError(msg)

def main():
    mod.ROOT=Path.cwd()/'state'
    mod.ROOT.mkdir()
    mod.PIN=src/'certificate.sha256'
    apk=(src/'input.apk').read_bytes()
    sha=hashlib.sha256(apk).hexdigest()
    subprocess.run(['/usr/bin/apksigner','verify','--verbose','--print-certs',str(src/'input.apk')],stdout=subprocess.DEVNULL,check=True)
    subprocess.run(['/usr/bin/aapt','dump','badging',str(src/'input.apk')],stdout=subprocess.DEVNULL,check=True)
    info=mod.verify(src/'input.apk')
    require(info=={'name':'0.0.4 Alpha','version':4},'Wrong Android build')
    print('APK_SIGNATURE_OK build4',sha,flush=True)
    env=dict(os.environ,PYTHONPATH=str(src/'dist')+':'+str(src),PYTHONDONTWRITEBYTECODE='1')
    code="import netscan_admin as n; from pathlib import Path; n.ROOT=Path.cwd()/'state'; from gunicorn.app.wsgiapp import run; run()"
    sock=Path.cwd()/'lab.sock'
    proc=subprocess.Popen(['/usr/bin/python3','-c',code,'--bind','unix:'+str(sock),
        '--log-level','error','netscan_admin:application'],env=env)
    def get(name,status):
        import http.client
        with socket.socket(socket.AF_UNIX) as s:
            s.settimeout(15); s.connect(str(sock))
            s.sendall(('GET /netscan/apk/'+name+' HTTP/1.0\r\nHost: localhost\r\n\r\n').encode())
            res=http.client.HTTPResponse(s)
            res.begin()
            require(res.status==status,'Unexpected WSGI status: '+str(res.status))
            return res.read()
    def action(op):
        return mod.handle(dict(action=op,version=4,bytes=len(apk),sha256=sha),io.BytesIO(apk))
    try:
        for i in range(100):
            if sock.exists() or proc.poll() is not None: break
            time.sleep(.1)
        require(proc.poll() is None and sock.exists(),'Gunicorn startup failed')
        action('apk_upload')
        get(sha+'.apk',404)
        action('apk_publish')
        require(json.loads(get('latest.json',200))['sha256']==sha,'Manifest mismatch')
        require(hashlib.sha256(get(sha+'.apk',200)).hexdigest()==sha,'Download mismatch')
        with tarfile.open('lab.tar','w') as archive: archive.add('state')
        action('apk_unpublish')
        get(sha+'.apk',404)
        with tarfile.open('lab.tar') as archive: archive.extractall('restore',filter='data')
        root=Path('restore/state')
        require(json.loads((root/'state.json').read_text())['apk']['sha256']==sha,'Restored manifest')
        require(hashlib.sha256((root/(sha+'.apk')).read_bytes()).hexdigest()==sha,'Restored APK')
        print('PRIVATE_PUBLICATION_AND_RESTORE_OK',flush=True)
    finally:
        if proc.poll() is None: proc.terminate()
        proc.wait(timeout=15)
if __name__=='__main__': main()
