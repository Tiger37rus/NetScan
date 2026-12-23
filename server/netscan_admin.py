#!/usr/bin/python3 -I
"""NetScan only. Run as the dedicated unprivileged netscan account."""
import datetime, fcntl, hashlib, json, os, re, subprocess, sys, tempfile
from pathlib import Path

ROOT = Path('/var/lib/netscan')
PIN = Path('/etc/netscan/certificate.sha256')
PACKAGE = 'ru.treenota.netscan'
MAX = 100 * 1024**2

def require(condition, message='Некорректный запрос NetScan.'):
    if not condition:
        raise ValueError(message)

def verify(path):
    def run(*cmd):
        return subprocess.run(cmd, check=True, stdout=subprocess.PIPE,
                              stderr=subprocess.DEVNULL, text=True, timeout=90).stdout
    out = run('/usr/bin/apksigner', 'verify', '--verbose', '--print-certs', str(path))
    certs = re.findall(r'^Signer #\d+ certificate SHA-256 digest: ([a-fA-F0-9]{64})\s*$', out, re.M)
    pin = PIN.read_text().strip().lower()
    require(len(certs)==1 and certs[0].lower()==pin,'Сертификат APK не совпадает с NetScan.')
    info = run('/usr/bin/aapt','dump','badging',str(path))
    match = re.match(r"package: name='ru\.treenota\.netscan' versionCode='(\d+)' versionName='([^'\r\n]{1,80})'",info)
    require(match and 'application-debuggable' not in info,'Нужен release APK NetScan.')
    version = int(match[1])
    require(0 < version <= 2100000000)
    return dict(name=match[2],version=version)

def write(path, data):
    tmp = path.with_suffix('.tmp')
    tmp.write_text(json.dumps(data,ensure_ascii=False),encoding='utf8')
    tmp.replace(path)

def load():
    path = ROOT/'state.json'
    if not path.exists():
        return dict(apk=None,apkDraft=None,apkHistory=[])
    return json.loads(path.read_text(encoding='utf8'))

def upload(a, stream, state):
    size, notes = a['bytes'], a.get('notes','')
    require(type(size) is int and 0<size<=MAX and isinstance(notes,str) and len(notes)<=500)
    require(not state['apkDraft'],'Сначала завершите работу с черновиком.')
    with tempfile.TemporaryDirectory(dir=ROOT) as folder:
        path = Path(folder)/'input.apk'
        sha = hashlib.sha256()
        with path.open('wb') as out:
            count = 0
            while count<size:
                chunk = stream.read(min(size-count,262144))
                require(chunk,'APK получен не полностью.')
                count += len(chunk)
                sha.update(chunk)
                out.write(chunk)
                print(f'NETSCAN_APK_PROGRESS:{count}:{size}',file=sys.stderr,flush=True)
        require(not stream.read(1) and sha.hexdigest()==a['sha256'],'Размер или SHA-256 не совпадает.')
        meta = verify(path)
        require(all(meta['version']>v['version'] for v in state['apkHistory']),'Увеличьте номер сборки.')
        state['apkDraft'] = dict(meta,size=size,notes=notes,sha256=sha.hexdigest())
        path.replace(ROOT/'draft.apk')

def handle(a, stream):
    state = load()
    op, draft, current = a['action'], state['apkDraft'], state['apk']
    if op=='apk_upload':
        upload(a,stream,state)
    elif op in ('apk_publish','apk_discard'):
        require(draft and (draft['version'],draft['sha256'])==(a['version'],a['sha256']),'Черновик изменился.')
        path = ROOT/'draft.apk'
        if op=='apk_publish':
            require(path.stat().st_size==draft['size'] and hashlib.sha256(path.read_bytes()).hexdigest()==draft['sha256'])
            info = verify(path)
            require(all(draft[k]==v for k,v in info.items()))
            dest = ROOT/(draft['sha256']+'.apk')
            if not dest.exists():
                os.link(path,dest)
            require(os.path.samefile(path,dest))
            state['apk'] = dict(draft,publishedAt=datetime.datetime.now(datetime.timezone.utc).isoformat())
            state['apkHistory'].insert(0,state['apk'])
        state['apkDraft'] = None
    elif op=='apk_unpublish':
        require(not draft and current and current['version']==a['version'],'Публикация изменилась.')
        state['apk'] = None
    else:
        require(op=='status')
    if op!='status':
        write(ROOT/'state.json',state)
        if op in ('apk_discard','apk_publish'):
            (ROOT/'draft.apk').unlink(missing_ok=True)
    for row in state['apkHistory']:
        row['current'] = bool(state['apk'] and row['version']==state['apk']['version'])
        row['available'] = (ROOT/(row['sha256']+'.apk')).is_file()
    return dict(state,ok=True,apkProtocol=2)

# Read-only WSGI endpoint behind HTTPS. Never serve the data directory as static files.
def application(env, start_response):
    def response(status, data):
        start_response(status,[('Content-Type','application/json'),('Cache-Control','no-store')])
        return [json.dumps(data,ensure_ascii=False).encode()]
    if env.get('REQUEST_METHOD')!='GET':
        return response('405 Method Not Allowed',{})
    row = load()['apk']
    path = env['PATH_INFO']
    if path=='/netscan/apk/latest.json':
        return response('200 OK',dict(row or {'version':0},package=PACKAGE))
    if not row or path!='/netscan/apk/download' and path!='/netscan/apk/'+row['sha256']+'.apk':
        return response('404 Not Found',{})
    f = (ROOT/(row['sha256']+'.apk')).open('rb')
    start_response('200 OK',[('Content-Type','application/vnd.android.package-archive'),
        ('Content-Disposition','attachment; filename="NetScan-build%d.apk"'%row['version']),
        ('Cache-Control','no-store'),('Content-Length',str(row['size']))])
    def chunks():
        with f:
            yield from iter(lambda:f.read(65536),b'')
    return chunks()

if __name__=='__main__':
    os.umask(0o027)
    try:
        with (ROOT/'lock').open('a') as lock:
            fcntl.flock(lock,fcntl.LOCK_EX)
            buf=sys.stdin.buffer
            request=json.loads(buf.readline(16384))
            result=handle(request,buf)
    except ValueError as exc:
        result=dict(ok=False,error=str(exc)[:160])
    except Exception:
        result=dict(ok=False,error='Не удалось проверить APK или состояние NetScan.')
    print(json.dumps(result,ensure_ascii=False))
