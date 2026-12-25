#!/usr/bin/python3 -I
"""NetScan only. Run as the dedicated unprivileged netscan account."""
import base64, struct, zlib
import ipaddress, datetime, fcntl, hashlib, json, os, re, subprocess, sys, tempfile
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

def operator_change(a, state):
    rows = state.setdefault('operators', [])
    require(a.get('revision') == state.get('operatorRevision', 0), 'Список изменился. Обновите страницу.')
    index = a.get('index')
    require(type(index) is int and -1 <= index < len(rows))
    if a['action'] == 'operator_delete':
        require(index >= 0)
        rows.pop(index)
    else:
        def field(key, limit):
            value = a.get(key, '')
            require(isinstance(value, str) and len(value)<=limit and value.isprintable())
            return value.strip()
        name, city = field('name', 64), field('city', 64)
        cidr, ac = field('cidr', 18), field('ac', 96)
        require(name and (cidr or ac), 'Укажите оператора и хотя бы один признак.')
        if cidr:
            try:
                network = ipaddress.IPv4Network(cidr, strict=True)
                require(network.prefixlen and str(network)==cidr)
            except ValueError:
                raise ValueError('Укажите адрес сети с префиксом, например 100.85.0.0/17.')
        row = dict(name=name, city=city, cidr=cidr, ac=ac)
        require(all(i==index or v!=row for i,v in enumerate(rows)), 'Такая запись уже есть.')
        if index==-1:
            require(len(rows)<2000,'Достигнут предел списка.')
            rows.append(row)
        else:
            rows[index]=row
    state['operatorRevision']=state.get('operatorRevision',0)+1

def trim_history(state, publishing=False):
    rows=state['apkHistory']
    current=state['apk']
    require(not current or (rows and rows[0]['sha256']==current['sha256']), 'Проверьте текущую публикацию.')
    if len(rows)>3:
        for row in rows[:3]:
            sha=row['sha256']
            require(re.fullmatch('[a-f0-9]{64}',sha))
            path=ROOT/'draft.apk' if publishing and row is current else ROOT/(sha+'.apk')
            require(not path.is_symlink() and path.is_file() and path.stat().st_size==row['size'],
                    'Одна из трёх последних сборок отсутствует или повреждена.')
            with path.open('rb') as f:
                require(hashlib.file_digest(f,'sha256').hexdigest()==sha,'Повреждён APK. Очистка остановлена.')
        state.setdefault('pendingRemoval',[]).extend(row['sha256'] for row in rows[3:])
        state['apkHistory']=rows[:3]

def cleanup(state):
    protected={row['sha256'] for row in state['apkHistory']+[state['apk'],state['apkDraft']] if row}
    remaining=[]
    for sha in set(state.get('pendingRemoval',[]))-protected:
        try:
            if not re.fullmatch('[a-f0-9]{64}',sha):
                remaining.append(sha)
                continue
            path=ROOT/(sha+'.apk')
            if path.is_symlink():
                remaining.append(sha)
                continue
            path.unlink(missing_ok=True)
        except OSError:
            remaining.append(sha)
    state['pendingRemoval']=remaining
    write(ROOT/'state.json',state)

def verified_logo(value):
    # Only the browser's rasterized, bounded, RGBA PNG is stored. Strip metadata.
    require(type(value) is str and 0<len(value)<=48000,'Слишком большой логотип.')
    try:
        png=base64.b64decode(value,validate=True)
        signature=bytes.fromhex('89504e470d0a1a0a')
        header=struct.pack('>IIBBBBB',80,80,8,6,0,0,0)
        require(png.startswith(signature))
        pos=8
        data=bytearray()
        while True:
            size,kind=struct.unpack_from('>I4s',png,pos)
            buf=png[pos+8:pos+8+size]
            crc,=struct.unpack_from('>I',png,pos+8+size)
            require(zlib.crc32(kind+buf)==crc)
            if pos==8: require(kind==b'IHDR' and buf==header)
            elif kind==b'IDAT': data.extend(buf)
            elif kind==b'IEND':
                require(not size and pos+12==len(png))
                break
            else: require(kind[0]&32)
            pos+=12+size
        decoder=zlib.decompressobj()
        pixels=decoder.decompress(data,80*321+1)
        require(decoder.eof and not decoder.unused_data and len(pixels)==80*321)
        require(all(f<=4 for f in pixels[::321]))
        def chunk(k,v):
            return struct.pack('>I',len(v))+k+v+struct.pack('>I',zlib.crc32(k+v))
        clean=signature+chunk(b'IHDR',header)+chunk(b'IDAT',zlib.compress(pixels,9))+chunk(b'IEND',b'')
        return base64.b64encode(clean).decode('ascii')
    except (ValueError,struct.error,zlib.error):
        raise ValueError('Некорректный логотип. Выберите другое изображение.') from None

def catalog(state):
    result=dict(schema=1,revision=state.get('operatorRevision',0),operators=state.get('operators',[]))
    if state.get('logos'): result['logos']=state['logos']
    return result

def save_group(a,state):
    rev=state.get('operatorRevision',0)
    require(type(a.get('revision')) is int and a['revision']==rev,'Список изменился. Обновите страницу.')
    rows=state.get('operators',[])
    index=a.get('index')
    require(type(index) is int and -1<=index<len(rows))
    def key(r):
        return r['name'].strip().lower(),r['city'].strip().lower()
    kept=[r for r in rows if index<0 or key(r)!=key(rows[index])]
    if a.get('delete') is True:
        require(index>=0)
    else:
        cidrs,acs=a.get('cidrs'),a.get('acs')
        require(type(cidrs) is list and type(acs) is list and 0<len(cidrs)+len(acs)<=2000,
                'Добавьте подсеть или имя концентратора.')
        require(all(type(v) is str and v.strip() for v in cidrs+acs))
        require(all(type(a.get(k)) is str for k in ('name','city')))
        require(all(key(r)!=key(a) for r in kept),'Оператор уже есть в этом городе. Откройте его карточку.')
        staging={'operators':kept}
        for k,values in [('cidr',cidrs),('ac',acs)]:
            for v in values:
                operator_change(dict(action='operator_save',revision=staging.get('operatorRevision',0),
                                     index=-1,name=a['name'],city=a['city'],**{k:v}),staging)
    logos=dict(state.get('logos',{}))
    if a.get('delete') is not True:
        brand=key(a)[0]
        if 'logo' in a:
            if a['logo'] is None: logos.pop(brand,None)
            else: logos[brand]=verified_logo(a['logo'])
        elif index>=0 and brand not in logos and key(rows[index])[0] in logos:
            logos[brand]=logos[key(rows[index])[0]]
    state.update(operators=kept,operatorRevision=rev+1,logos=logos)

def handle(a, stream):
    state = load()
    op, draft, current = a['action'], state['apkDraft'], state['apk']
    if op=='operator_group':
        save_group(a,state)
    elif op in ('operator_save','operator_delete'):
        operator_change(a,state)
    elif op=='apk_prune':
        require(a.get('revision')==[v['version'] for v in state['apkHistory']], 'История изменилась.')
    elif op=='apk_upload':
        upload(a,stream,state)
    elif op in ('apk_publish','apk_discard'):
        require(draft and (draft['version'],draft['sha256'])==(a['version'],a['sha256']),'Черновик изменился.')
        path = ROOT/'draft.apk'
        if op=='apk_publish':
            require(path.stat().st_size==draft['size'] and hashlib.sha256(path.read_bytes()).hexdigest()==draft['sha256'])
            info = verify(path)
            require(all(draft[k]==v for k,v in info.items()))
            require(not current or state['apkHistory'][0]['sha256']==current['sha256'])
            state['apk'] = dict(draft,publishedAt=datetime.datetime.now(datetime.timezone.utc).isoformat())
            state['apkHistory'].insert(0,state['apk'])
        state['apkDraft'] = None
    elif op=='apk_unpublish':
        require(not draft and current and current['version']==a['version'],'Публикация изменилась.')
        state['apk'] = None
    else:
        require(op=='status')
    if op in ('apk_publish','apk_prune'):
        trim_history(state, op=='apk_publish')
    if op=='apk_publish':
        dest = ROOT/(draft['sha256']+'.apk')
        if not dest.exists():
            os.link(path,dest)
        require(not dest.is_symlink() and os.path.samefile(path,dest))
    if op.startswith('operator_'):
        brands={r['name'].strip().lower() for r in state['operators']}
        state['logos']={k:v for k,v in state.get('logos',{}).items() if k in brands}
        require(len(json.dumps(catalog(state),ensure_ascii=False).encode())<=2*1024*1024,
                'Справочник превысит 2 МБ. Уменьшите число логотипов.')
    if op!='status':
        write(ROOT/'state.json',state)
        if op in ('apk_discard','apk_publish'):
            (ROOT/'draft.apk').unlink(missing_ok=True)
        if op in ('apk_prune','apk_publish') and state.get('pendingRemoval'):
            cleanup(state)
    state.setdefault('operators',[])
    state.setdefault('operatorRevision',0)
    state['operatorLogos']=True
    state['operatorGroups']=True
    state['apkKeep']=3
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
    state = load()
    if env['PATH_INFO']=='/netscan/apk/operators.json':
        return response('200 OK',catalog(state))
    row = state['apk']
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
            request=json.loads(buf.readline(1048576))
            result=handle(request,buf)
    except ValueError as exc:
        result=dict(ok=False,error=str(exc)[:160])
    except Exception:
        result=dict(ok=False,error='Не удалось проверить APK или состояние NetScan.')
    print(json.dumps(result,ensure_ascii=False))
