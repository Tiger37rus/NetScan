import hashlib, os, json, shutil, subprocess, tempfile, unittest, zipfile, shlex
from pathlib import Path
from unittest.mock import patch
import install as m
import setup_windows as w

class Bootstrap(unittest.TestCase):
    def test_signed_loader(self):
        with tempfile.TemporaryDirectory() as td:
            root=Path(td)
            key=root/'test.pem'
            pub=root/'test.pub'
            z=root/'stage.zip'
            with zipfile.ZipFile(z,'w') as archive:
                for name in w.FILES+('netscan_admin.py','revision'):
                    archive.writestr(name,'print("OK")' if name=='install.py' else 'test')
            sha=m.digest(z)
            (root/'msg').write_text('NETSCAN-BOOTSTRAP-V5:'+sha)
            m.call('openssl','genpkey','-algorithm','ED25519','-out',key)
            m.call('openssl','pkey','-in',key,'-pubout','-out',pub)
            sig=m.call('openssl','pkeyutl','-sign','-inkey',key,'-rawin','-in',root/'msg')
            with patch.object(w,'LOADER',w.LOADER.replace('/etc/treenota-server-updates/release-public.pem',str(pub))):
                for signature,expected in [(sig,True),(bytes(64),False)]:
                    args=shlex.split(w.remote_command('/var/tmp/ns-stage.0123456789',sha,signature))[1:]
                    args[-3]=str(z)
                    result=subprocess.run(args,capture_output=True)
                    self.assertEqual(result.returncode==0,expected,result.stderr)
                    self.assertEqual(b'OK' in result.stdout,expected)
    def test_drift(self):
        with tempfile.TemporaryDirectory() as td:
            f=Path(td)/'test'
            f.write_bytes(b'old')
            before=m.digest(f)
            m.replace(f,b'new',before)
            self.assertRaises(RuntimeError,m.replace,f,b'bad',before)
            self.assertEqual(f.read_bytes(),b'new')

    def trial(self,fail):
        with tempfile.TemporaryDirectory() as td:
            root=Path(td)
            env=dict(FS=root,SITE_LOCK=root/'lock',SAVE_DIR=root/'save',src=root/'src',CURRENT=root/'current')
            for name in ('API','BACK','OPT','ETC','DATA','UNIT','HELPER','SUDO'):
                env[name]=root/str(getattr(m,name)).lstrip('/')
                env[name].parent.mkdir(parents=True,exist_ok=True)
            env['SAVE_DIR'].mkdir()
            env['UNIT'].mkdir()
            env['src'].mkdir()
            (env['src']/'dist').mkdir()
            for name in w.FILES+('revision','netscan_admin.py'):
                (env['src']/name).write_text('test')
            env['CURRENT'].write_text('{"build":67,"stage":"completed"}')
            changes={env['BACK']:b'backup',env['API']:b'api'}
            for p in changes:p.write_text('old')
            original={str(p):m.digest(p) for p in changes}
            real=m.call
            def mock(*a,**kwargs):
                if a[0]=='install':
                    target=Path(a[-1])
                    if a[-2]=='/dev/null':target.touch()
                    else:shutil.copyfile(a[-2],target)
                if a[:2]==('systemctl','enable'):
                    link=env['UNIT']/'sockets.target.wants/netscan.socket'
                    link.parent.mkdir()
                    link.symlink_to(env['UNIT']/'netscan.socket')
                if a[:2]==('systemctl','disable'):linkpath.unlink()
                if a[0]=='curl':return b'{"version":0,"package":"ru.treenota.netscan"}'
                if a[0]=='runuser':return b'{"apkProtocol":2}'
                if a[0]=='tar':
                    if fail:raise RuntimeError('simulated archive failure')
                    return real(*a,**kwargs)
                return b''
            linkpath=env['UNIT']/'sockets.target.wants/netscan.socket'
            with patch.multiple(m,**env),patch.object(m.plan,'EXPECTED',original),patch.object(m,'call',mock),patch.object(m,'preflight',return_value=changes),patch.object(m,'state'),patch.object(m.shutil,'chown'):
                if fail:
                    with self.assertRaisesRegex(RuntimeError,'simulated archive failure'):m.install(changes,'hash')
                    for p in changes:self.assertEqual(p.read_bytes(),b'old')
                    for p in m.plan.PATHS:self.assertFalse(os.path.lexists(root/p),p)
                else:
                    m.install(changes,'hash')
                    for p in changes:self.assertEqual(p.read_bytes(),changes[p])
    def test_install(self):self.trial(False)
    def test_rollback(self):self.trial(True)
