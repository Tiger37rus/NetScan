"""Temporary test on Ubuntu 24.04. No package install, no system service and no sudo."""
import os, sys, re, json, hashlib, subprocess, shutil, pwd
from pathlib import Path
src=Path(__file__).resolve().parent
VERSION='20.1.0-6ubuntu0.1'

def require(ok,msg):
    if not ok: raise RuntimeError(msg)

def output(*args):
    return subprocess.check_output(args,timeout=120).decode()

def main():
    require(pwd.getpwuid(os.geteuid()).pw_name=='treenota' and os.uname().nodename=='vps.treenota.ru','Unexpected VPS user or host')
    require(src==Path.cwd() and src.parent==Path('/var/tmp') and src.name.startswith('ns-stage.') and
            src.stat().st_uid==os.getuid() and src.stat().st_mode & 0o077==0,'Private temporary directory required')
    require('VERSION_ID="24.04"' in Path('/etc/os-release').read_text(),'OS changed')
    require(shutil.disk_usage(src).free>3*1024**3,'Low disk space')
    for name in ['nginx.service','phonescan.service','treenota-backup.timer','treenota-server-update-worker.timer']:
        require(output('systemctl','is-active',name).strip()=='active',name)
    spec='python3-gunicorn='+VERSION
    index=output('apt-cache','show',spec)
    expected=re.findall(r'^SHA256: ([0-9a-f]{64})$',index,re.M)
    require(len(set(expected))==1,'Package version not available')
    output('apt-get','download',spec)
    deb,=src.glob('*.deb')
    require(hashlib.sha256(deb.read_bytes()).hexdigest()==expected[0],'Package checksum')
    output('dpkg-deb','-x',str(deb),'unpack')
    (src/'unpack/usr/lib/python3/dist-packages').rename(src/'dist')
    print('GUNICORN_PACKAGE_OK',VERSION)
    lab=src/'test'
    lab.mkdir(mode=0o700)
    env=dict(os.environ,HOME=str(lab),TMPDIR=str(lab),JAVA_TOOL_OPTIONS='-Djava.io.tmpdir='+str(lab))
    subprocess.run(['/usr/bin/python3','-IB','-u',str(src/'rehearse.py')],cwd=lab,env=env,check=True)
if __name__=='__main__': main()
