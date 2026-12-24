import hashlib, io, tempfile, unittest
from pathlib import Path
from unittest.mock import patch
import netscan_admin as mod

original_verify=mod.verify

class Release(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        for name,value in [('ROOT',Path(tmp.name)),('verify',lambda path:dict(version=2,name='0.0.2 Alpha'))]:
            p=patch.object(mod,name,value)
            p.start()
            self.addCleanup(p.stop)
        self.sha=hashlib.sha256(b'abc').hexdigest()
    def call(self,op,data=b'abc'):
        return mod.handle(dict(action=op,version=2,sha256=self.sha,bytes=3,notes='тест'),io.BytesIO(data))
    def get(self,name):
        status=[]
        result=b''.join(mod.application(dict(PATH_INFO='/netscan/apk/'+name,REQUEST_METHOD='GET'),
            lambda s,h:status.append(s)))
        return status[0],result
    def test_flow(self):
        self.call('apk_upload')
        path=self.sha+'.apk'
        self.assertEqual(self.get(path)[0],'404 Not Found')
        self.assertEqual(self.get('download')[0],'404 Not Found')
        self.assertEqual(self.call('apk_publish')['apk']['notes'],'тест')
        self.assertEqual(self.get(path)[1],b'abc')
        self.assertEqual(self.get('download'),('200 OK',b'abc'))
        self.assertIn(b'"version": 2',self.get('latest.json')[1])
        self.call('apk_unpublish')
        self.assertEqual(self.get(path)[0],'404 Not Found')
        self.assertEqual(self.get('download')[0],'404 Not Found')
        self.assertRaises(ValueError,self.call,'apk_upload')
    def test_download_switches_only_on_publication(self):
        self.call('apk_upload')
        self.call('apk_publish')
        next_data = b'next release'
        digest = hashlib.sha256(next_data).hexdigest()
        args = dict(version=3, sha256=digest, bytes=len(next_data))
        with patch.object(mod, 'verify', return_value=dict(version=3, name='Next')):
            mod.handle(dict(args, action='apk_upload'), io.BytesIO(next_data))
            self.assertEqual(self.get('download'), ('200 OK', b'abc'))
            self.assertEqual(self.get(digest+'.apk')[0], '404 Not Found')
            mod.handle(dict(args, action='apk_publish'), io.BytesIO())
        self.assertEqual(self.get('download'), ('200 OK', next_data))
        self.assertEqual(self.get(digest+'.apk'), self.get('download'))
        self.assertEqual(self.get(self.sha+'.apk')[0], '404 Not Found')

    def test_reject(self):
        for data in (b'a',b'abcd',b'xxx'):
            self.assertRaises(ValueError,self.call,'apk_upload',data)
        self.assertRaises(ValueError,self.call,'save')
        self.call('apk_upload')
        (mod.ROOT/'draft.apk').write_bytes(b'zzz')
        self.assertRaises(ValueError,self.call,'apk_publish')
        self.assertIsNone(self.call('apk_discard')['apkDraft'])

    def test_metadata(self):
        pin=mod.ROOT/'pin'
        pin.write_text(self.sha)
        cert='Signer #1 certificate SHA-256 digest: '+self.sha
        package="package: name='ru.treenota.netscan' versionCode='2' versionName='0.0.2 Alpha'"
        from types import SimpleNamespace
        def read(c,p):
            with patch.object(mod,'PIN',pin),patch.object(mod.subprocess,'run',side_effect=[
                SimpleNamespace(stdout=c),SimpleNamespace(stdout=p)]):
                return original_verify(mod.ROOT/'demo.apk')
        with patch.object(mod,'verify',original_verify):
            self.assertEqual(read(cert,package)['version'],2)
            self.assertRaises(ValueError,read,cert,package+'\\napplication-debuggable')
            self.assertRaises(ValueError,read,cert,package.replace('netscan','phonescan'))
            self.assertRaises(ValueError,read,cert.replace(self.sha,'f'*64),package)
