import unittest,tempfile
from unittest.mock import patch
from pathlib import Path
from deploy import upgrade7 as u

class Upgrade(unittest.TestCase):
    def setUp(self):
        tmp=tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root=Path(tmp.name)
        self.paths=[root/'web',root/'cli']
        self.backup=root/'save'
        self.backup.mkdir()
        for p in self.paths:p.write_bytes(b'old')
        self.restarts=[]
    def apply(self,probe):
        with patch.object(u,'OLD',{u.digest(b'old')}):
            u.apply(self.paths,b'new',self.backup,lambda:self.restarts.append(1),probe)
    def test_apply_twice(self):
        self.apply(lambda:None)
        self.apply(lambda:None)
        self.assertEqual(len(self.restarts),1)
        for p in self.paths:
            self.assertEqual(p.read_bytes(),b'new')
            self.assertEqual((self.backup/p.name).read_bytes(),b'old')
    def test_probe_rollback(self):
        with self.assertRaises(RuntimeError):self.apply(lambda:u.require(False,'probe'))
        for p in self.paths:self.assertEqual(p.read_bytes(),b'old')
        self.assertEqual(len(self.restarts),2)
    def test_unknown_stops(self):
        self.paths[1].write_bytes(b'other')
        with self.assertRaises(RuntimeError):self.apply(lambda:None)
        self.assertEqual(self.paths[0].read_bytes(),b'old')
        self.assertFalse(self.restarts)

class Windows(unittest.TestCase):
    def test_confirm_or_skip(self):
        from deploy import update_windows as w
        import json
        for answer in ['n','y']:
            calls=[]
            def run(args,input,timeout):
                calls.append(json.loads(input))
                return json.dumps(dict(ok=True,apkKeep=3,apkHistory=[dict(version=i) for i in
                    ([5,4,3,2,1] if len(calls)==1 else [5,4,3])])).encode()
            with patch('builtins.input',return_value=answer),patch.object(w.subprocess,'check_output',run):
                w.prune_history(['ssh'])
            self.assertEqual(len(calls),2 if answer=='y' else 1)
            if answer=='y':self.assertEqual(calls[-1],dict(action='apk_prune',revision=[5,4,3,2,1]))
