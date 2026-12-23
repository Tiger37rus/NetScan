"""Isolated test image only. No production credentials, persistent mounts or external network."""
import hashlib, http.client, json, os, pwd, socket, subprocess, sys, tarfile, time
from pathlib import Path

def check(ok, message):
    if not ok:
        raise RuntimeError(message)

def setup_socket():
    name='/run/netscan-download.sock'
    sock=socket.socket(socket.AF_UNIX)
    sock.bind(name)
    sock.listen(128)
    web=pwd.getpwnam('www-data')
    os.chown(name,web.pw_uid,web.pw_gid)
    os.chmod(name,0o600)
    user=pwd.getpwnam('netscan-web')
    os.setgroups([])
    os.setgid(user.pw_gid)
    os.setuid(user.pw_uid)
    os.dup2(sock.fileno(),3)
    os.set_inheritable(3,True)
    os.environ.update(LISTEN_PID=str(os.getpid()),LISTEN_FDS='1',PYTHONDONTWRITEBYTECODE='1')
    os.execv('/usr/bin/gunicorn',['gunicorn','--workers','2','--timeout','90','netscan_admin:application'])

def admin(action, data=b'', **fields):
    packet=json.dumps(dict(action=action,**fields)).encode()+b'\n'+data
    result=subprocess.run(['runuser','-u','treenota','--','sudo','-n','-u','netscan',
        '/usr/local/bin/netscan-admin'],input=packet,stdout=subprocess.PIPE,check=True,timeout=200)
    return json.loads(result.stdout)

def fetch(path='latest.json',status=200):
    conn=http.client.HTTPConnection('127.0.0.1',18791,timeout=15)
    try:
        conn.request('GET','/netscan/apk/'+path)
        resp=conn.getresponse()
        check(resp.status==status,(path,resp.status,status))
        return resp.read()
    finally:
        conn.close()

def digest(data):
    return hashlib.sha256(data).hexdigest()

def exercise():
    check(admin('status')['apkProtocol']==2,'Admin protocol')
    for _ in range(60):
        try:
            if json.loads(fetch())['version']==0:
                break
        except (OSError,RuntimeError):
            time.sleep(.2)
    else:
        raise RuntimeError('No initial status via nginx')
    print('SOCKET_NGINX_ADMIN_OK')
    apk=Path('/input.apk').read_bytes()
    check(0<len(apk)<=104857600,'Invalid APK size')
    sha=digest(apk)
    name=sha+'.apk'
    reply=admin('apk_upload',apk,bytes=len(apk),notes='NetScan lab',sha256=sha)
    check(reply.get('ok'),reply.get('error'))
    row=reply['apkDraft']
    check(row['version']==4 and row['name']=='0.0.4 Alpha' and row['sha256']==sha,'Unexpected APK')
    fetch(name,404)
    fetch('state.json',404)
    print('SIGNED_APK_DRAFT_OK',sha)
    check(admin('apk_publish',version=4,sha256=sha)['ok'],'Publish')
    meta=json.loads(fetch())
    check(meta['version']==4 and meta['sha256']==sha and meta['package']=='ru.treenota.netscan','Manifest')
    check(digest(fetch(name))==sha,'Download')
    print('DIRECT_DOWNLOAD_OK')
    # Standalone data restore into a fresh directory, no active writers.
    with tarfile.open('/tmp/state.tar.gz','w:gz') as archive:
        archive.add('/var/lib/netscan',arcname='state')
    check(admin('apk_unpublish',version=4)['ok'],'Withdraw')
    fetch(name,404)
    check(json.loads(fetch())['version']==0,'Stale manifest')
    check(not admin('apk_upload',apk,bytes=len(apk),sha256=sha)['ok'],'Duplicate accepted')
    dest=Path('/tmp/restore')
    dest.mkdir()
    with tarfile.open('/tmp/state.tar.gz') as archive:
        archive.extractall(dest,filter='data')
    restored=dest/'state'
    check(json.loads((restored/'state.json').read_text())['apk']==meta_without_package(meta),'Restored state')
    check(digest((restored/name).read_bytes())==sha,'Restored bytes')
    print('WITHDRAW_DUPLICATE_RESTORE_OK')

def meta_without_package(meta):
    return {k:v for k,v in meta.items() if k!='package'}

if __name__=='__main__':
    check(Path('/.dockerenv').exists() and Path('/input.apk').is_file(),'Run inside Docker lab only')
    if sys.argv[1:]==['socket']:
        setup_socket()
    conf=Path('/tmp/lab.conf')
    conf.write_text('user www-data; worker_processes 1; events {} http { server { listen 127.0.0.1:18791;\n'
        +Path('deploy/netscan.nginx').read_text()+'\nlocation / {return 404;} } }')
    for cmd in [['nginx','-t','-c',str(conf)],['gunicorn','--version'],['apksigner','version'],['aapt','version']]:
        subprocess.run(cmd,check=True)
    subprocess.run(['apksigner','verify','--verbose','--print-certs','/input.apk'],check=True,stdout=subprocess.DEVNULL)
    subprocess.run(['aapt','dump','badging','/input.apk'],check=True,stdout=subprocess.DEVNULL)
    gun=subprocess.Popen([sys.executable,'-B',__file__,'socket'])
    try:
        ngx=subprocess.Popen(['nginx','-c',str(conf),'-g','daemon off;'])
        try:
            exercise()
        finally:
            ngx.terminate()
            ngx.wait(timeout=10)
    finally:
        if gun.poll() is None: gun.terminate()
        gun.wait(timeout=15)
    print('NETSCAN_LAB_PASS')
