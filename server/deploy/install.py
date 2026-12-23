"""First-time setup for the verified PlanetaHost baseline. No upgrades in place."""
import os, sys, json, hashlib, subprocess, tempfile, shutil, pwd, grp, fcntl, signal, time, re
from pathlib import Path
src=Path(__file__).resolve().parent
sys.path.insert(0,str(src))
import plan

API=Path(plan.API)
BACK=Path(plan.BACKUP)
OPT=Path('/opt/netscan')
DATA=Path('/var/lib/netscan')
ETC=Path('/etc/netscan')
UNIT=Path('/etc/systemd/system')
HELPER=Path('/usr/local/bin/netscan-admin')
SUDO=Path('/etc/sudoers.d/netscan')
VERSION='20.1.0-6ubuntu0.1'
CURRENT=Path('/var/lib/treenota-server-updates/current.json')
NEW=[OPT,ETC,DATA,HELPER,SUDO,UNIT/'netscan.service',UNIT/'netscan.socket',
     UNIT/'sockets.target.wants/netscan.socket',Path('/run/netscan-download.sock')]
def require(ok,why):
    if not ok: raise RuntimeError(why)
def call(*args,body=None,cwd=None):
    return subprocess.run(args,cwd=cwd,check=True,input=body,stdout=subprocess.PIPE,timeout=240).stdout
def digest(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()
def state():
    j=json.loads(CURRENT.read_bytes())
    require((j.get('build'),j.get('stage'),j.get('package_digest'))==(67,'completed',
        '3a73fcaf4332bc014347c8037aba5562a80a917da20400f5dbe80b30bc37f014'),'TreeNota build changed')
    for p in (API,BACK):
        require(p.is_file() and not p.is_symlink() and p.stat().st_uid==0,'Unexpected path '+str(p))
        plan.guard(str(p),p.read_bytes())
    for name in ['phonescan.service','nginx.service','treenota-backup.timer','treenota-server-update-worker.timer']:
        call('systemctl','is-active',name)
    require(not Path('/var/lib/treenota-backup/live-transaction.json').exists(),'Recovery running')
    require(not Path('/etc/nginx/treenota-recovery.lock').exists(),'Recovery lock')
    require(shutil.disk_usage('/var').free>3*1024**3,'Low disk space')

def preflight():
    require(os.geteuid()==0 and os.uname().nodename=='vps.treenota.ru','Unexpected VPS')
    require('VERSION_ID="24.04"' in Path('/etc/os-release').read_text(),'OS changed')
    state()
    for p in NEW: require(not os.path.lexists(p),'Already exists: '+str(p))
    for who in ('netscan','netscan-web'):
        for lookup in (pwd.getpwnam,grp.getgrnam):
            try: lookup(who)
            except KeyError: continue
            raise RuntimeError('Existing account/group: '+who)
    call('nginx','-t')
    require(call('systemctl','is-active','nginx.service').strip()==b'active','nginx')
    require(call('id','-u','www-data').strip().isdigit(),'nginx user')
    call('visudo','-cf',str(src/'netscan.sudoers'))
    existing=call('systemctl','list-unit-files','--no-legend','--no-pager').decode().splitlines()
    require(not any(line.startswith(('netscan.service ','netscan.socket ')) for line in existing),'Existing systemd units')
    api,backup=plan.render(API.read_text(),BACK.read_text())
    call('bash','-n',body=backup.encode())
    return {API:api.encode(),BACK:backup.encode()}

def dependency():
    spec='python3-gunicorn='+VERSION
    index=call('apt-cache','show',spec).decode()
    expected=re.findall(r'^SHA256: ([0-9a-f]{64})$',index,re.M)
    require(len(set(expected))==1,'Package version not available')
    src.chmod(0o711)
    download=src/'apt'
    download.mkdir(mode=0o700)
    shutil.chown(download,user='_apt')
    call('runuser','-u','_apt','--','apt-get','download',spec,cwd=download)
    deb,=download.glob('*.deb')
    require(deb.is_file() and not deb.is_symlink() and digest(deb)==expected[0],'Package checksum')
    verified=src/'verified.deb'
    shutil.copyfile(deb,verified)
    require(digest(verified)==expected[0],'Package changed')
    call('dpkg-deb','-x',str(verified),str(src/'unpack'))
    shutil.copytree(src/'unpack/usr/lib/python3/dist-packages',src/'dist',symlinks=True)
    for p in [src/'dist',*(src/'dist').rglob('*')]:
        require(not p.is_symlink(),'Unexpected dependency symlink')
        p.chmod(0o755 if p.is_dir() else 0o644)
    return expected[0]

def replace(path, data, expected):
    fd,temp=tempfile.mkstemp(dir=path.parent,prefix='.netscan-')
    try:
        with os.fdopen(fd,'wb') as out:
            out.write(data)
            st=path.stat()
            os.fchown(fd,st.st_uid,st.st_gid)
            os.fchmod(fd,st.st_mode & 0o777)
            out.flush();os.fsync(fd)
        require(not path.is_symlink() and digest(path)==expected,'Concurrent edit '+str(path))
        os.replace(temp,path)
    finally:
        Path(temp).unlink(missing_ok=True)

SITE_LOCK=Path('/var/lib/treenota-backup/site.lock')
SAVE_DIR=Path('/var/backups')
FS=Path('/')
def install(changes,dep):
    with open(SITE_LOCK,'a') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
        require(preflight()==changes,'Candidate changed')
        save=Path(tempfile.mkdtemp(prefix='netscan-before-',dir=SAVE_DIR))
        print('Rollback directory:',save,flush=True)
        for p in changes:
            shutil.copy2(p,save/p.name)
            plan.guard(str(p),(save/p.name).read_bytes())
        undo=[]
        def run(*cmd): return call(*cmd)
        def put(source,target,mode='0644'):
            require(not os.path.lexists(target),'Unexpected file '+str(target))
            run('install','-m',mode,str(source),str(target))
            undo.append((str(target),lambda:target.unlink(missing_ok=True)))
        def folder(p):
            p.mkdir(mode=0o755)
            undo.append((str(p),lambda:shutil.move(str(p),str(save/(p.parent.name+'-netscan')))))
        def modify(p):
            sha=hashlib.sha256(changes[p]).hexdigest()
            replace(p,changes[p],plan.EXPECTED[str(p)])
            undo.append((str(p),lambda:replace(p,(save/p.name).read_bytes(),sha)))
        def account(name,group):
            run('useradd','--system',*group,'-M','-d','/nonexistent','-s','/usr/sbin/nologin',name)
            undo.append((name,lambda:run('userdel',name)))
        try:
            account('netscan',['-U'])
            account('netscan-web',['-g','netscan'])
            for p in (ETC,OPT,DATA): folder(p)
            shutil.copytree(src/'dist',OPT/'dist')
            put(src/'netscan_admin.py',OPT/'netscan_admin.py')
            put(src/'netscan_admin.py',HELPER,'0755')
            put(src/'certificate.sha256',ETC/'certificate.sha256')
            (ETC/'revision').write_text((src/'revision').read_text()+'python3-gunicorn '+VERSION+' '+dep+'\n')
            shutil.chown(DATA,user='netscan',group='netscan')
            DATA.chmod(0o2750)
            run('install','-m','0640','-o','netscan','-g','netscan','/dev/null',str(DATA/'lock'))
            for name in ('netscan.service','netscan.socket'):
                put(src/name,UNIT/name)
            run('systemd-analyze','verify',str(UNIT/'netscan.socket'),str(UNIT/'netscan.service'))
            run('systemctl','daemon-reload')
            undo.append(('service',lambda:run('systemctl','stop','netscan.service')))
            undo.append(('socket',lambda:run('systemctl','disable','--now','netscan.socket')))
            run('systemctl','enable','--now','netscan.socket')
            def probe(url,*flags):
                for i in range(10):
                    try:
                        ans=call('curl','-fsS','--noproxy','*','--max-time','5',*flags,url)
                        if json.loads(ans)=={'package':'ru.treenota.netscan','version':0}: return
                    except (ValueError,subprocess.CalledProcessError): pass
                    time.sleep(1)
                raise RuntimeError('Endpoint not ready')
            probe('http://localhost/netscan/apk/latest.json','--unix-socket','/run/netscan-download.sock')
            state()
            require(not (DATA/'state.json').exists(),'Unexpected live state')
            run('runuser','-u','www-data','--','curl','-fsS','--noproxy','*','--max-time','8','--unix-socket','/run/netscan-download.sock','http://localhost/netscan/apk/latest.json')
            modify(BACK)
            modify(API)
            run('nginx','-t')
            run('systemctl','reload','nginx')
            probe('https://api.treenota.ru/netscan/apk/latest.json','--resolve','api.treenota.ru:443:127.0.0.1')
            run('systemctl','is-active','phonescan.service')
            check_state=json.loads(CURRENT.read_bytes())
            require(check_state.get('build')==67 and check_state.get('stage')=='completed','Server baseline changed')
            put(src/'netscan.sudoers',SUDO,'0440')
            run('visudo','-c')
            reply=call('runuser','-u','treenota','--','sudo','-n','-u','netscan',str(HELPER),body=b'{"action":"status"}\n')
            require(json.loads(reply).get('apkProtocol')==2,'Admin status failed')
            # Exercise the actual allowlist under the backup lock before reporting success.
            for path in plan.PATHS:
                require((FS/path).exists(),'Missing backup path '+path)
            archive=save/'netscan-baseline.tar.gz'
            run('tar','-czf',str(archive),'-C',str(FS),*plan.PATHS)
            run('tar','-dzf',str(archive),'-C',str(FS))
            print('NETSCAN_BACKUP_BASELINE_OK',flush=True)
            for p in changes: require(digest(p)==hashlib.sha256(changes[p]).hexdigest(),'Change detected')
            print('NETSCAN_INSTALL_OK - no APK published',flush=True)
        except BaseException:
            failed=[]
            for name,fn in reversed(undo):
                try: fn()
                except BaseException: failed.append(name)
            try:
                run('systemctl','daemon-reload')
                if digest(API)==plan.EXPECTED[str(API)]:
                    run('nginx','-t');run('systemctl','reload','nginx')
            except BaseException: failed.append('reload')
            for p in changes:
                if not p.is_file() or digest(p)!=plan.EXPECTED[str(p)]: failed.append(str(p))
            print('ROLLBACK CHECK REQUIRED' if failed else 'ORIGINAL_CONFIG_RESTORED',failed,'Original files:',save,flush=True)
            raise

if __name__=='__main__':
    os.umask(0o022)
    os.environ['PATH']='/usr/sbin:/usr/bin:/sbin:/bin'
    def cancel(*args): raise InterruptedError('Connection interrupted')
    for sig in (signal.SIGHUP,signal.SIGTERM): signal.signal(sig,cancel)
    changes=preflight()
    print('BASELINE_OK. Preparing local Gunicorn package.',flush=True)
    dep=dependency()
    print('GUNICORN_OK. Installing NetScan.',flush=True)
    install(changes,dep)
