"""Local Windows entry point for existing NetScan installations. No signing material is sent."""
import json, base64, shutil, hashlib, os, re, subprocess, sys, tempfile, zipfile
from pathlib import Path

BASE=Path(__file__).resolve().parents[2]
HOST='treenota@62.173.154.77'
FILES=('upgrade8.py',)
def check(ok,why):
    if not ok: raise RuntimeError(why)
def run(*a):
    return subprocess.check_output(a,cwd=BASE).strip()
LOADER="""import sys,hashlib,zipfile,tempfile,subprocess,io
from pathlib import Path
with tempfile.TemporaryDirectory(dir='/var/tmp') as tmp:
    data=Path(sys.argv[1]).read_bytes()
    if hashlib.sha256(data).hexdigest()!=sys.argv[2]: sys.exit('SHA256 mismatch')
    msg=Path(tmp)/'receipt'
    msg.write_bytes(('NETSCAN-UPGRADE-V8:'+sys.argv[2]).encode('ascii'))
    sig=Path(tmp)/'receipt.sig'
    sig.write_bytes(bytes.fromhex(sys.argv[3]))
    subprocess.run(['/usr/bin/openssl','pkeyutl','-verify','-pubin','-inkey','/etc/treenota-server-updates/release-public.pem','-rawin','-in',msg,'-sigfile',sig],check=True)
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        if sorted(archive.namelist())!=sorted(EXPECTED): sys.exit('Unexpected package files')
        archive.extractall(tmp)
    sys.exit(subprocess.call(['/usr/bin/python3','-IB','-u','upgrade8.py'],cwd=tmp))
"""
def remote_command(remote,sha,sig):
    check(re.fullmatch(r'/var/tmp/ns-stage\.[a-zA-Z0-9]{10}',remote) and re.fullmatch('[a-f0-9]{64}',sha),'Invalid parameters')
    code="EXPECTED="+repr(FILES+('netscan_admin.py','revision'))+chr(10)+LOADER
    payload=base64.b64encode(code.encode()).decode()
    return f"""sudo /usr/bin/python3 -IB -c 'import base64;exec(base64.b64decode("{payload}"))' {remote}/stage.zip {sha} {sig.hex()}"""

def prune_history(ssh):
    def api(payload):
        raw=subprocess.check_output([*ssh,'sudo -n -u netscan /usr/local/bin/netscan-admin'],
            input=(json.dumps(payload)+chr(10)).encode(),timeout=180)
        data=json.loads(raw)
        check(data.get('ok') and data.get('apkKeep')==3,'Check NetScan status in Admin')
        return data
    state=api({'action':'status'})
    revision=[v['version'] for v in state['apkHistory']]
    count=max(0,len(revision)-3)+len(state.get('pendingRemoval',[]))
    if count:
        print('Keep builds:',revision[:3],'/ old APK entries:',count)
        if input('Permanently remove old NetScan APKs and history now? [y/N] ').strip().lower()!='y':
            print('Cleanup skipped. Available in Admin > NetScan.')
            return
        state=api({'action':'apk_prune','revision':revision})
        check(not state.get('pendingRemoval') and [v['version'] for v in state['apkHistory']]==revision[:3],
              'Cleanup incomplete. Check Admin > NetScan.')
    print('NETSCAN_RETENTION_OK',len(state['apkHistory']))

def main():
    if input('Update NetScan only and restart netscan.service? [y/N] ').strip().lower()!='y':return
    home=Path.home()
    check(run('git','remote','get-url','origin').decode().rstrip('/').removesuffix('.git') in
          ('https://github.com/Tiger37rus/NetScan','git@github.com:Tiger37rus/NetScan'),'Unexpected repository')
    signing=Path(os.environ['LOCALAPPDATA'])/'TreeNota-ReleaseSigning'
    private=signing/'release-private.pem'
    public=signing/'release-public.pem'
    check(private.is_file() and public.is_file(),'Existing TreeNota release signing files not found. Do not generate replacements.')
    openssl=Path(os.environ.get('ProgramFiles',r'C:\Program Files'))/'Git/usr/bin/openssl.exe'
    if not openssl.is_file(): openssl=shutil.which('openssl')
    check(openssl,'Missing OpenSSL')
    check(run('git','branch','--show-current')==b'main','Use main')
    check(not run('git','status','--porcelain','--','server','UPDATE_NETSCAN_SERVER.bat'),'Local changes in server files')
    rev=run('git','rev-parse','HEAD').decode()
    check(run('git','ls-remote','--exit-code','origin','refs/heads/main').split()[0].decode()==rev,'Update NetScan from main first')
    print('Upgrade NetScan on vps.treenota.ru. No APK upload. Enter sudo password only in this window.')
    print('NetScan server 0.0.8 build 8 / Git',rev,flush=True)
    opt=['-o','StrictHostKeyChecking=yes','-o','BatchMode=yes','-o','ConnectTimeout=15','-o','ServerAliveInterval=20']
    key=home/'.ssh/treenota-deploy'
    if key.is_file(): opt+=['-i',str(key),'-o','IdentitiesOnly=yes']
    check(os.environ.get('TREENOTA_VPS_SSH',HOST)==HOST,'Admin SSH host differs')
    ssh=['ssh',*opt,HOST]
    check(run(*ssh,'hostname')==b'vps.treenota.ru','Unexpected VPS hostname')
    # Build from the approved Git revision only.
    with tempfile.TemporaryDirectory() as td:
        bundle=Path(td)/'stage.zip'
        with zipfile.ZipFile(bundle,'w') as z:
            for name in FILES+('netscan_admin.py',):
                path='server/'+('' if name=='netscan_admin.py' else 'deploy/')+name
                z.writestr(name,subprocess.check_output(['git','show',rev+':'+path],cwd=BASE))
            z.writestr('revision',rev+'\n')
        sha=hashlib.sha256(bundle.read_bytes()).hexdigest()
        msg=Path(td)/'receipt'
        sig=Path(td)/'receipt.sig'
        msg.write_bytes(('NETSCAN-UPGRADE-V8:'+sha).encode('ascii'))
        run(openssl,'pkeyutl','-sign','-inkey',private,'-rawin','-in',msg,'-out',sig)
        run(openssl,'pkeyutl','-verify','-pubin','-inkey',public,'-rawin','-in',msg,'-sigfile',sig)
        check(sig.stat().st_size==64,'Expected Ed25519 signature')
        print('LOCAL_SIGNATURE_OK',flush=True)
        remote=run(*ssh,'mktemp -d /var/tmp/ns-stage.XXXXXXXXXX').decode()
        check(re.fullmatch(r'/var/tmp/ns-stage\.[a-zA-Z0-9]{10}',remote),'Unexpected staging directory')
        try:
            subprocess.run(['scp',*opt,str(bundle),HOST+':'+remote+'/stage.zip'],check=True)
            # Copy into a root-owned temporary directory and verify before executing.
            cmd=remote_command(remote,sha,sig.read_bytes())
            status=subprocess.run(['ssh','-tt',*opt,HOST,cmd]).returncode
            check(status==0,'Remote install exited with status '+str(status)+'. See VPS message above.')
        finally:
            subprocess.run([*ssh,'rm -f -- '+remote+'/stage.zip && rmdir -- '+remote],check=False)
    prune_history(ssh)
if __name__=='__main__':
    try: main()
    except Exception as e:
        print('STOP:',str(e)[:250])
        sys.exit(1)
