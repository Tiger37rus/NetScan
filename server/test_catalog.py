import unittest,io,json,hashlib,tempfile
from pathlib import Path
from unittest.mock import patch
import netscan_admin as m

class Catalog(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root=Path(tmp.name)
        mock=patch.object(m,'ROOT',self.root)
        mock.start()
        self.addCleanup(mock.stop)
    def call(self,action,**kw):
        return m.handle(dict(action=action,**kw),io.BytesIO())
    def test_group_round_trip(self):
        r=self.call('operator_group',revision=0,index=-1,name='МТС',city='Иваново',
                    cidrs=['100.85.0.0/17','100.85.128.0/17'],acs=['bras-1','bras-2'])
        self.assertTrue(r['operatorGroups'])
        self.assertEqual(len(r['operators']),4)
        with self.assertRaises(ValueError):
            self.call('operator_group',revision=1,index=0,name='МТС',city='Иваново',
                      cidrs=['100.85.0.0/17','100.85.128.1/17'],acs=[])
        env=dict(PATH_INFO='/netscan/apk/operators.json',REQUEST_METHOD='GET')
        data=json.loads(b''.join(m.application(env,lambda *a:None)))
        self.assertEqual(data,dict(schema=1,revision=1,operators=r['operators']))
    def test_shared_logo(self):
        import struct,base64,zlib
        def chunk(k,v):
            return struct.pack('>I',len(v))+k+v+struct.pack('>I',zlib.crc32(k+v))
        png=bytes.fromhex('89504e470d0a1a0a')+chunk(b'IHDR',struct.pack('>IIBBBBB',80,80,8,6,0,0,0))
        png+=chunk(b'tEXt',b'Author'+bytes(1)+b'test')
        png+=chunk(b'IDAT',zlib.compress((bytes(1)+bytes([255,0,0,255])*80)*80))+chunk(b'IEND',b'')
        logo=base64.b64encode(png).decode()
        def save(rev,i,city,**kw):
            return self.call('operator_group',revision=rev,index=i,name='МТС',city=city,acs=[city],cidrs=[],**kw)
        save(0,-1,'Иваново',logo=logo)
        r=save(1,-1,'Москва')
        self.assertTrue(r['operatorLogos'])
        self.assertEqual(list(r['logos']),['мтс'])
        self.assertNotIn(b'Author',base64.b64decode(r['logos']['мтс']))
        env=dict(PATH_INFO='/netscan/apk/operators.json',REQUEST_METHOD='GET')
        data=json.loads(b''.join(m.application(env,lambda *a:None)))
        self.assertEqual(data['logos'],r['logos'])
        for bad in ['bad',logo[:-8],base64.b64encode(b'<svg/>').decode()]:
            with self.assertRaises(ValueError):save(2,0,'Иваново',logo=bad)
        self.assertEqual(save(2,0,'Иваново',delete=True)['logos'],r['logos'])
        self.assertEqual(save(3,0,'Москва',logo=None)['logos'],{})
        save(4,0,'Москва',logo=logo)
        self.assertEqual(save(5,0,'Москва',delete=True)['logos'],{})
    def seed(self,count):
        rows=[]
        for i in range(count,0,-1):
            data=str(i).encode()
            sha=hashlib.sha256(data).hexdigest()
            (self.root/(sha+'.apk')).write_bytes(data)
            rows.append(dict(version=i,sha256=sha,size=len(data)))
        m.write(self.root/'state.json',dict(apk=rows[0],apkHistory=rows,apkDraft=None))
        return rows
    def test_existing(self):
        self.seed(6)
        (self.root/'draft.apk').write_bytes(b'draft')
        with self.assertRaises(ValueError):self.call('apk_prune',revision=[1])
        self.assertEqual(len(self.call('status')['apkHistory']),6)
        self.call('apk_prune',revision=[6,5,4,3,2,1])
        self.assertEqual([r['version'] for r in m.load()['apkHistory']],[6,5,4])
        self.assertEqual(len(list(self.root.glob('*.apk'))),4)
        self.assertEqual((self.root/'draft.apk').read_bytes(),b'draft')
    def test_publish(self):
        rows=self.seed(4)
        data=b'5'
        sha=hashlib.sha256(data).hexdigest()
        with patch.object(m,'verify',return_value=dict(version=5,name='ok')):
            m.handle(dict(action='apk_upload',bytes=1,sha256=sha),io.BytesIO(data))
            with patch.object(m,'write',side_effect=OSError):
                with self.assertRaises(OSError):self.call('apk_publish',version=5,sha256=sha)
            for row in rows:self.assertTrue((self.root/(row['sha256']+'.apk')).is_file())
            self.call('apk_publish',version=5,sha256=sha)
        self.assertEqual(len(list(self.root.glob('*.apk'))),3)
        self.assertEqual(m.load()['apk']['version'],5)
    def test_corruption(self):
        rows=self.seed(4)
        (self.root/(rows[1]['sha256']+'.apk')).write_bytes(b'x')
        with self.assertRaises(ValueError):self.call('apk_prune',revision=[4,3,2,1])
        self.assertEqual(len(list(self.root.glob('*.apk'))),4)
    def test_operators(self):
        self.seed(4)
        row=dict(name='МТС',city='Иваново',cidr='100.85.0.0/17',ac='')
        self.call('operator_save',revision=0,index=-1,**row)
        with self.assertRaises(ValueError):self.call('operator_delete',revision=0,index=0)
        data=json.loads(b''.join(m.application(dict(PATH_INFO='/netscan/apk/operators.json',REQUEST_METHOD='GET'),lambda *a:None)))
        self.assertEqual(data,dict(schema=1,revision=1,operators=[row]))
        row['cidr']='100.85.80.4/17'
        with self.assertRaises(ValueError):self.call('operator_save',revision=1,index=0,**row)
        self.call('operator_save',revision=1,index=0,name='Тест',ac='AC1')
        self.call('operator_delete',revision=2,index=0)
        self.assertEqual(m.load()['operators'],[])
        self.assertEqual(len(m.load()['apkHistory']),4)
    def test_retry(self):
        self.seed(4)
        with patch.object(Path,'unlink',side_effect=PermissionError()):
            d=self.call('apk_prune',revision=[4,3,2,1])
        self.assertEqual(len(d['pendingRemoval']),1)
        self.assertFalse(self.call('apk_prune',revision=[4,3,2])['pendingRemoval'])
        self.assertEqual(len(list(self.root.glob('*.apk'))),3)

class Groups(unittest.TestCase):
    def test_group(self):
        state={}
        a=dict(index=-1,name='МТС',city='Иваново',revision=0,cidrs=['100.85.0.0/17','100.85.128.0/17'],acs=['one','two'])
        m.save_group(a,state)
        self.assertEqual(len(state['operators']),4)
        for changes in [dict(revision=0),dict(acs=['one','one']),dict(cidrs=['1.1.1.1/24']),dict(index=-1)]:
            with self.assertRaises(ValueError):
                m.save_group(dict(a,index=0,revision=1)|changes,state)
            self.assertEqual(state['operatorRevision'],1)
            self.assertEqual(len(state['operators']),4)
        m.save_group(dict(a,index=0,revision=1,cidrs=[]),state)
        self.assertEqual(len(state['operators']),2)
        m.save_group(dict(index=0,revision=2,delete=True),state)
        self.assertEqual(state['operators'],[])
