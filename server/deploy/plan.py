"""Read-only deployment planning. Never writes to the host configuration."""
from pathlib import Path
import hashlib, json
from difflib import unified_diff

BASE = Path(__file__).resolve().parent
API = '/etc/nginx/sites-enabled/treenota-api'
BACKUP = '/usr/local/sbin/treenota-backup'
EXPECTED = {
    API:'ccd26df1aaf8354ca55a1b79a7dfd94c48a6f40efc213f92149945554a378b3e',
    BACKUP:'45f3706a0a3dad03cc71c64ebff062e056e6002e19e38d0ac186e465540c4052'
}
PATHS = ('var/lib/netscan','etc/netscan','opt/netscan','usr/local/bin/netscan-admin',
         'etc/sudoers.d/netscan','etc/systemd/system/netscan.service',
         'etc/systemd/system/netscan.socket','etc/systemd/system/sockets.target.wants/netscan.socket')
def guard(path, data):
    if hashlib.sha256(data).hexdigest()!=EXPECTED[path]:
        raise ValueError('STOP: changed '+path)

def once(src, marker, replacement):
    if src.count(marker)!=1:
        raise ValueError('STOP: missing or ambiguous anchor')
    return src.replace(marker,replacement)

def render(api, backup):
    if 'netscan' in api.lower() or 'netscan' in backup.lower():
        raise ValueError('STOP: existing NetScan configuration')
    marker='    location ^~ /phonescan/ {'
    api=once(api,marker,(BASE/'netscan.nginx').read_text()+'\n'+marker)
    marker='backup_progress pack\nexec 8</var/lib/phonescan/admin.lock'
    block="""# NetScan: copy consistent data under the writer lock.
for ns_item in """+' '.join(PATHS)+"""; do
  [[ -e "/$ns_item" ]] || { echo "Missing NetScan path: $ns_item" >&2; exit 1; }
  paths+=("$ns_item")
done
[[ -f /var/lib/netscan/lock && ! -L /var/lib/netscan/lock ]]
exec {ns_lock}</var/lib/netscan/lock
flock -w 120 -x "$ns_lock" || exit 1
"""
    backup=once(backup,marker,block+marker)
    end='flock -u 8\nexec 8<&-\n'
    return api,once(backup,end,end+'flock -u "$ns_lock"\nexec {ns_lock}<&-\n')

if __name__=='__main__':
    state=json.loads(Path('/var/lib/treenota-server-updates/current.json').read_text())
    if (state.get('build'),state.get('stage'),state.get('package_digest'))!=(67,'completed','3a73fcaf4332bc014347c8037aba5562a80a917da20400f5dbe80b30bc37f014'):
        raise SystemExit('STOP: server revision changed')
    old={p:Path(p).read_bytes() for p in EXPECTED}
    for path,data in old.items():
        guard(path,data)
    result=render(old[API].decode(),old[BACKUP].decode())
    for path,after in zip((API,BACKUP),result):
        print(path, 'candidate SHA256',hashlib.sha256(after.encode()).hexdigest())
        print(''.join(unified_diff(old[path].decode().splitlines(True),after.splitlines(True),n=0)))
