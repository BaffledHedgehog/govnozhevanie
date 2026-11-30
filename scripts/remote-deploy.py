"""Internal SFTP transport for deploy-mod.ps1; the hosting console stops/starts the server."""
import argparse
import hashlib
import re
from pathlib import Path
from urllib.parse import urlsplit,unquote
import paramiko

ROOT=Path(__file__).resolve().parent.parent

def connect():
    lines=[x.strip() for x in (ROOT/'sftp.txt').read_text(encoding='utf-8-sig').splitlines() if x.strip()]
    address=next(x for x in lines if x.startswith('sftp://'))
    uri=urlsplit(address)
    fields={}
    for line in lines:
        if line==address:continue
        key,value=line.split(':',1)
        fields[key.strip().lower()]=value.strip().strip('\"\'')
    client=paramiko.SSHClient()
    for name in ['sftp-known_hosts','remote-hosts']:
        path=ROOT/'.tools'/name
        if path.exists():client.load_host_keys(str(path))
    client.set_missing_host_key_policy(paramiko.RejectPolicy())
    try:
        client.connect(uri.hostname,port=uri.port or 22,username=unquote(uri.username) if uri.username else fields['user'],
                       password=unquote(uri.password) if uri.password else fields['password'],
                       look_for_keys=False,allow_agent=False,timeout=15,banner_timeout=15,auth_timeout=15)
    except Exception:
        client.close()
        raise RuntimeError('SFTP connection failed; credential details withheld') from None
    return client

def digest(file):
    value=hashlib.sha256()
    while chunk:=file.read(131072):value.update(chunk)
    return value.hexdigest()

def mkdir(sftp,path):
    try:sftp.stat(path)
    except FileNotFoundError:sftp.mkdir(path)

def confirm_stopped(sftp,recover_watchdog_crash=False):
    with sftp.open('logs/latest.log','rb') as log:
        log.seek(max(0,sftp.stat('logs/latest.log').st_size-262144))
        tail=log.read().decode('utf8',errors='replace')
    drained=tail.rfind('Successfully drained database queue')
    stopping=tail.rfind('Stopping server')
    if recover_watchdog_crash:
        # Operator must first verify the process is offline in the hosting panel.
        # A deadlocked tick cannot execute stop/save; require an actual native watchdog report.
        startup=max(tail.rfind(marker) for marker in ['Loading Minecraft','Starting minecraft server version','Done ('])
        fatal=tail.rfind('Considering it to be crashed, server will forcibly shutdown.')
        reports=list(re.finditer(r'This crash report has been saved to: .*?(/crash-reports/(crash-[\w.-]+\.txt))',tail))
        if fatal <= startup or not reports or reports[-1].start() <= fatal:
            raise RuntimeError('Watchdog recovery requires a completed crash report from the latest startup')
        with sftp.open(reports[-1].group(1).lstrip('/'),'rb') as report:
            header=report.read(4096).decode('utf8',errors='replace')
        if 'Description: Watching Server' not in header:
            raise RuntimeError('Recovery report is not a native server-watchdog crash')
        print('Recovering a stopped watchdog crash; the frozen tick could not finish world/Ledger saves.')
        return
    if drained<0 or stopping<0 or drained<stopping:
        raise RuntimeError('Stop server and finish world/Ledger saves before deployment')
    # A fresh startup invalidates the previous save marker, even if it has not reached Done yet.
    if any(tail.rfind(marker)>drained for marker in ['Loading Minecraft','Starting minecraft server version','Done (']):
        raise RuntimeError('Server restarted after the last completed save')

def deploy(sftp,source,mod_id,recover_watchdog_crash=False):
    confirm_stopped(sftp,recover_watchdog_crash)
    old=[name for name in sftp.listdir('mods') if name.endswith('.jar') and
         (name.startswith(mod_id) or mod_id=='govnoshevanie2' and name.startswith('serenoteny'))]
    if len(old)>1:raise RuntimeError('Multiple content jars found; refusing ambiguous replacement')
    with source.open('rb') as file:expected=digest(file)
    pending=f'mods/.{mod_id}-update.tmp'
    destination=f'mods/{source.name}'
    backup=f'backups/{mod_id}-mod/previous.jar'
    mkdir(sftp,'backups');mkdir(sftp,f'backups/{mod_id}-mod')
    sftp.put(str(source),pending)
    with sftp.open(pending,'rb') as file:actual=digest(file)
    if actual!=expected:
        sftp.remove(pending)
        raise RuntimeError('Uploaded jar checksum mismatch')
    moved=False
    try:
        if old:
            try:sftp.remove(backup)
            except FileNotFoundError:pass
            sftp.rename('mods/'+old[0],backup);moved=True
        sftp.rename(pending,destination)
    except Exception:
        if moved:
            try:sftp.stat(destination)
            except FileNotFoundError:sftp.rename(backup,'mods/'+old[0])
        raise RuntimeError('Replacement failed; previous jar recovery attempted') from None
    print('Remote deployment complete; SHA-256:',expected)
    print('Previous jar retained outside mods; worlds and configuration preserved.')

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar',type=Path,required=True)
    parser.add_argument('--mod-id',default='govnoshevanie2')
    parser.add_argument('--recover-watchdog-crash',action='store_true',
                        help='Recover a native watchdog crash only after verifying the process is offline in the hosting panel')
    args=parser.parse_args()
    if not re.fullmatch('[a-z][a-z0-9_-]*',args.mod_id) or not args.jar.is_file() or args.jar.suffix!='.jar':
        parser.error('Expected an existing jar and a simple mod namespace')
    client=None
    try:
        client=connect()
        with client.open_sftp() as sftp:deploy(sftp,args.jar.resolve(),args.mod_id,args.recover_watchdog_crash)
    except Exception as error:
        # Never expose a transport exception or URL containing runtime credentials.
        print('Remote deployment failed:',str(error) if isinstance(error,RuntimeError) else type(error).__name__)
        raise SystemExit(1)
    finally:
        if client:client.close()
