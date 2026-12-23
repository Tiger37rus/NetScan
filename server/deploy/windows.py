"""Temporary NetScan test, without sudo. No signing material is sent."""
import hashlib, os, re, subprocess, sys, tempfile, zipfile
from pathlib import Path

BASE=Path(__file__).resolve().parents[2]
HOST='treenota@62.173.154.77'
FILES=('certificate.sha256','rehearse.py','check_vps.py')
def check(ok,why):
    if not ok: raise RuntimeError(why)
def run(*a):
    return subprocess.check_output(a,cwd=BASE).strip()
def main():
    home=Path.home()
    check(run('git','remote','get-url','origin').decode().rstrip('/').removesuffix('.git') in
          ('https://github.com/Tiger37rus/NetScan','git@github.com:Tiger37rus/NetScan'),'Unexpected repository')
    apk=home/'Desktop/Project/NetScan/Releases/NetScan-0.0.4-Alpha-build4.apk'
    check(apk.is_file() and 0<apk.stat().st_size<=104857600,'Expected APK: '+str(apk))
    check(run('git','branch','--show-current')==b'main','Use main')
    check(not run('git','status','--porcelain','--','server','CHECK_NETSCAN.bat'),'Local changes in server files')
    rev=run('git','rev-parse','HEAD').decode()
    check(run('git','ls-remote','--exit-code','origin','refs/heads/main').split()[0].decode()==rev,'Update NetScan from main first')
    print('NetScan server 0.0.4 build 4 / Git',rev,flush=True)
    print('Private temporary test on VPS. No installation or publication.',flush=True)
    opt=['-o','StrictHostKeyChecking=yes','-o','BatchMode=yes','-o','ConnectTimeout=15','-o','ServerAliveInterval=20']
    key=home/'.ssh/treenota-deploy'
    if key.is_file(): opt+=['-i',str(key),'-o','IdentitiesOnly=yes']
    check(os.environ.get('TREENOTA_VPS_SSH',HOST)==HOST,'Admin SSH host differs')
    ssh=['ssh',*opt,HOST]
    check(run(*ssh,'hostname')==b'vps.treenota.ru','Unexpected VPS hostname')
    # Copy only the allowlisted revision and the single signed APK.
    with tempfile.TemporaryDirectory() as td:
        bundle=Path(td)/'stage.zip'
        with zipfile.ZipFile(bundle,'w') as z:
            for name in FILES+('netscan_admin.py',):
                path='server/'+('' if name=='netscan_admin.py' else 'deploy/')+name
                z.writestr(name,subprocess.check_output(['git','show',rev+':'+path],cwd=BASE))
            z.writestr('revision',rev+'\n')
            z.write(apk,'input.apk')
        sha=hashlib.sha256(bundle.read_bytes()).hexdigest()
        remote=run(*ssh,'mktemp -d /var/tmp/ns-stage.XXXXXXXXXX').decode()
        check(re.fullmatch(r'/var/tmp/ns-stage\.[a-zA-Z0-9]{10}',remote),'Unexpected staging directory')
        try:
            subprocess.run(['scp',*opt,str(bundle),HOST+':'+remote+'/stage.zip'],check=True)
            # Only the existing unprivileged user can access this temporary directory.
            check(run(*ssh,'cd '+remote+' && sha256sum stage.zip').split()[0].decode()==sha,'Transfer checksum mismatch')
            subprocess.run([*ssh,'cd '+remote+' && umask 077 && /usr/bin/python3 -IB -m zipfile -e stage.zip . && /usr/bin/python3 -IB -u check_vps.py'],check=True)
        finally:
            # mktemp generated the path; format was checked before the try block.
            subprocess.run([*ssh,'rm -rf -- '+remote],check=True)
        print('NETSCAN_CHECK_PASS - temporary files removed. Nothing installed.')
if __name__=='__main__':
    try: main()
    except Exception as e:
        print('STOP:',str(e)[:250])
        sys.exit(1)
