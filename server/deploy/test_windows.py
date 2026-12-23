import hashlib, tempfile, unittest, zipfile
from pathlib import Path
from unittest.mock import patch
import windows as w

class Launcher(unittest.TestCase):
    def simulate(self, bad):
        with tempfile.TemporaryDirectory() as d:
            apk=Path(d)/'Desktop/Project/NetScan/Releases/NetScan-0.0.4-Alpha-build4.apk'
            apk.parent.mkdir(parents=True)
            apk.write_bytes(b'fake')
            events=[]
            def run(*cmd):
                if cmd[0]=='git':
                    return {'remote':b'https://github.com/Tiger37rus/NetScan.git','branch':b'main',
                      'status':b'','rev-parse':b'abc','ls-remote':b'abc refs/heads/main'}[cmd[1]]
                if cmd[-1]=='hostname':return b'vps.treenota.ru'
                if 'mktemp' in cmd[-1]:return b'/var/tmp/ns-stage.1234567890'
                return b'bad' if bad else self.sha
            def submit(cmd,**kw):
                if cmd[0]=='scp':
                    self.sha=hashlib.sha256(Path(cmd[-2]).read_bytes()).hexdigest().encode()
                    with zipfile.ZipFile(cmd[-2]) as z:
                        self.assertEqual(set(z.namelist()),set(w.FILES)|{'revision','netscan_admin.py','input.apk'})
                    events.append('copy')
                elif 'rm -rf' in cmd[-1]:events.append('clean')
                else:
                    self.assertNotIn('sudo',cmd[-1])
                    events.append('check')
            with patch.object(w.Path,'home',return_value=Path(d)),patch.object(w,'run',run),patch.object(w.subprocess,'check_output',return_value=b'code'),patch.object(w.subprocess,'run',submit),patch.dict(w.os.environ,{'TREENOTA_VPS_SSH':w.HOST}):
                if bad:self.assertRaises(RuntimeError,w.main)
                else:w.main()
            self.assertEqual(events,['copy','clean'] if bad else ['copy','check','clean'])
    def test_valid(self):self.simulate(False)
    def test_mismatch(self):self.simulate(True)
