"""Upgrade only the two installed NetScan programs, never the main TreeNota service."""
import fcntl, hashlib, json, os, stat, subprocess, tempfile
from pathlib import Path

WEB=Path('/opt/netscan/netscan_admin.py')
CLI=Path('/usr/local/bin/netscan-admin')
OLD={'4d33fdd42b0dce9b70d9e0e99f48b1c0c4ff153f5c5516a06ff49a6dc6dcd3d1',
     '25f6096bd36b91ba526ea0b3634aeb81195a578deda7e4dfd0cb48acb8b23ebf',
     '4d4155fa45c7a008c43823f16570b24100a762eb52b64edb2c308ea254ec1587',
     'ce7058214fc6312029517579f30ac9191a128e16210c33f0138d6af584e3bb97'}
DATA=Path('/var/lib/netscan')

def require(ok,why):
    if not ok: raise RuntimeError(why)

def digest(data):
    return hashlib.sha256(data).hexdigest()

def replace(target,data):
    meta=target.lstat()
    with tempfile.NamedTemporaryFile(dir=target.parent,delete=False) as out:
        tmp=Path(out.name)
        try:
            out.write(data)
            out.flush()
            os.fchown(out.fileno(),meta.st_uid,meta.st_gid)
            os.fchmod(out.fileno(),stat.S_IMODE(meta.st_mode))
            os.fsync(out.fileno())
            os.replace(tmp,target)
        finally:
            tmp.unlink(missing_ok=True)

def apply(paths,payload,backup,restart,probe):
    originals={}
    for path in paths:
        require(path.is_file() and not path.is_symlink(),'Unexpected target')
        data=path.read_bytes()
        require(digest(data) in OLD or data==payload,'Unknown installed version: '+str(path))
        originals[path]=data
    if all(data==payload for data in originals.values()):
        probe()
        return
    for path,data in originals.items():
        (backup/path.name).write_bytes(data)
        require((backup/path.name).read_bytes()==data,'Backup mismatch')
    changed=[]
    try:
        for path in paths:
            require(path.read_bytes()==originals[path],'Concurrent change')
            replace(path,payload)
            changed.append(path)
            require(path.read_bytes()==payload,'Installed content mismatch')
        restart()
        probe()
    except BaseException:
        for path in reversed(changed):
            replace(path,originals[path])
        if changed:restart()
        raise

def main():
    require(os.geteuid()==0,'Root required')
    os.umask(0o077)
    payload=Path('netscan_admin.py').read_bytes()
    compile(payload,'netscan_admin.py','exec')
    for p in (WEB,CLI):
        require(p.lstat().st_uid==0 and not p.lstat().st_mode & 0o022,'Unsafe file owner or mode')
    def restart():
        subprocess.run(['systemctl','restart','netscan.service'],check=True,timeout=40)
    def fetch(name):
        return json.loads(subprocess.check_output(['curl','-fsS','--noproxy','*','--max-time','10',
            '--unix-socket','/run/netscan-download.sock','http://localhost/netscan/apk/'+name]))
    def probe():
        require(fetch('latest.json')==latest,'APK response changed')
        catalog=fetch('operators.json')
        require(catalog.get('schema')==1 and catalog['operators']==state.get('operators',[]) and catalog.get('logos',{})==state.get('logos',{}),'Operator check failed')
        # Run the installed CLI code as netscan without taking a second lock.
        script="import runpy; m=runpy.run_path('/usr/local/bin/netscan-admin'); s=m['handle']({'action':'status'},None); assert s['operatorLogos']; print(s['apkKeep'])"
        require(subprocess.check_output(['runuser','-u','netscan','--','/usr/bin/python3','-IB','-c',script],timeout=10).strip()==b'3','CLI check failed')
    with open('/var/lib/treenota-backup/site.lock','a') as site, os.fdopen(os.open(DATA/'lock',os.O_RDONLY|os.O_NOFOLLOW),'rb') as lock:
        for f in (site,lock):fcntl.flock(f,fcntl.LOCK_EX|fcntl.LOCK_NB)
        latest=fetch('latest.json')
        path=DATA/'state.json'
        require(not path.is_symlink(),'Unexpected state link')
        raw=path.read_bytes() if path.exists() else b'{}'
        state=json.loads(raw)
        backup=Path(tempfile.mkdtemp(prefix='netscan-v8-',dir='/var/backups'))
        (backup/'state.json').write_bytes(raw)
        print('BACKUP',backup,flush=True)
        apply((WEB,CLI),payload,backup,restart,probe)
        print('NETSCAN_SERVER_8_OK', 'published:',len(state.get('apkHistory',[])),flush=True)
        print('Old APK cleanup is available in Admin > NetScan.')
if __name__=='__main__':main()
