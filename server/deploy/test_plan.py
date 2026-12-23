import unittest, tempfile, subprocess, tarfile
from pathlib import Path
from plan import guard, API, BACKUP, render, PATHS

A='server {\n    location ^~ /phonescan/ {\n        proxy_pass http://127.0.0.1:8791/;\n    }\n}\n'
B="""set -eu
paths=(var/lib/phonescan)
backup_progress(){ :; }
backup_progress pack
exec 8</var/lib/phonescan/admin.lock
flock -w 120 -x 8
tar -czf "$TMP" -C / "${paths[@]}"
flock -u 8
exec 8<&-
"""
class Plan(unittest.TestCase):
    def test_guard(self):
        for p in (API,BACKUP):
            self.assertRaises(ValueError,guard,p,b'changed')
        for a,b in [(A+A,B),(A,''),(A,B+B),render(A,B)]:
            self.assertRaises(ValueError,render,a,b)

    def test_backup(self):
        api,script=render(A,B)
        self.assertIn(A[A.index('    location'):],api)
        self.assertIn('proxy_pass http://unix:/run/netscan-download.sock;',api)
        subprocess.run(['bash','-n'],input=script,text=True,check=True)
        with tempfile.TemporaryDirectory() as d:
            root=Path(d)
            files=list(PATHS[3:])+['var/lib/phonescan/admin.lock','var/lib/phonescan/old.apk',
              'var/lib/netscan/lock','var/lib/netscan/state.json','var/lib/netscan/file.apk',
              'etc/netscan/certificate.sha256','opt/netscan/netscan_admin.py']
            for name in files:
                p=root/name
                p.parent.mkdir(parents=True,exist_ok=True)
                p.write_text(name)
            cmd=script.replace('/var/lib/','./var/lib/').replace('"/$ns_item"','"./$ns_item"').replace('-C / ','-C . ')
            subprocess.run(['bash','-c','TMP=site.tar.gz\n'+cmd],cwd=root,check=True)
            with tarfile.open(root/'site.tar.gz') as archive:
                for name in files:
                    self.assertEqual(archive.extractfile(name).read().decode(),name)
