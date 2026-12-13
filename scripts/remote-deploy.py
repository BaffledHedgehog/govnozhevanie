"""Internal SFTP transport for deploy-mod.ps1; the hosting console stops/starts the server."""
import argparse
import hashlib
import json
import re
import time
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

def confirm_forced_stop(proof_path, tail):
    proof=json.loads(Path(proof_path).read_text(encoding='utf-8-sig'))
    age=time.time()-proof.get('observed_at_epoch',0)
    if proof.get('user_authorized') is not True or proof.get('panel_state')!='offline' or not 0<=age<=300:
        raise RuntimeError('Forced-stop recovery requires fresh offline panel proof and explicit user authorization')
    if proof.get('log_tail_sha256')!=hashlib.sha256(tail.encode('utf8')).hexdigest():
        raise RuntimeError('Server log changed after offline proof; refusing forced-stop recovery')


def confirm_stopped(sftp,recover_watchdog_crash=False,forced_stop_proof=None):
    with sftp.open('logs/latest.log','rb') as log:
        log.seek(max(0,sftp.stat('logs/latest.log').st_size-262144))
        tail=log.read().decode('utf8',errors='replace')
    if forced_stop_proof:
        confirm_forced_stop(forced_stop_proof,tail)
        return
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

def replace_offline_file(sftp, source, destination):
    """Use standard SFTP with rollback when the host rejects POSIX replacement."""
    try:
        sftp.posix_rename(source, destination)
        return
    except OSError:
        pass
    retired = destination + '.govnoshevanie2-previous.tmp'
    try:
        sftp.stat(retired)
    except FileNotFoundError:
        pass
    else:
        raise RuntimeError('Previous interrupted file replacement requires recovery: ' + retired)
    try:
        sftp.stat(destination)
        exists = True
    except FileNotFoundError:
        exists = False
    if exists:
        sftp.rename(destination, retired)
    try:
        sftp.rename(source, destination)
    except Exception:
        if exists:
            sftp.rename(retired, destination)
        raise
    if exists:
        sftp.remove(retired)


def update_pause_when_empty(sftp):
    """Set only the native empty-server pause property, with one recoverable backup."""
    path='server.properties'
    backup='backups/govnoshevanie2-mod/previous-server.properties'
    temp=path+'.govnoshevanie2-update.tmp'
    backup_temp=backup+'.tmp'
    with sftp.open(path,'rb') as file:original=file.read()
    matches=list(re.finditer(rb'(?:(?<=\n)|(?<=\r)|\A)pause-when-empty-seconds=([^\r\n]*)',original))
    if len(matches)>1:raise RuntimeError('Found duplicate pause-when-empty-seconds properties')
    if matches:
        match=matches[0]
        if match.group(1)==b'1':return False
        updated=original[:match.start(1)]+b'1'+original[match.end(1):]
    else:
        existing_newline=re.search(rb'\r\n|\r|\n',original)
        newline=existing_newline.group(0) if existing_newline else b'\n'
        separator=b'' if not original or original.endswith((b'\n',b'\r')) else newline
        updated=original+separator+b'pause-when-empty-seconds=1'+newline
    mkdir(sftp,'backups');mkdir(sftp,'backups/govnoshevanie2-mod')
    try:
        with sftp.open(backup_temp,'wb') as file:file.write(original)
        replace_offline_file(sftp,backup_temp,backup)
        with sftp.open(temp,'wb') as file:file.write(updated)
        replace_offline_file(sftp,temp,path)
    except Exception:
        for leftover in (temp,backup_temp):
            try:sftp.remove(leftover)
            except Exception:pass
        try:
            with sftp.open(path,'rb') as file:restored=file.read()==original
        except Exception:
            restored=False
        if restored:
            raise RuntimeError('server.properties replacement failed; original kept') from None
        raise RuntimeError('server.properties replacement incomplete; keep server stopped; original backup retained at '+backup) from None
    return True

def deploy(sftp,source,mod_id,recover_watchdog_crash=False,wait_for_clean_stop=False,forced_stop_proof=None):
    if forced_stop_proof and (recover_watchdog_crash or wait_for_clean_stop):
        raise RuntimeError('Forced-stop recovery cannot be combined with other stop modes')
    if not wait_for_clean_stop: confirm_stopped(sftp,recover_watchdog_crash,forced_stop_proof)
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
    if wait_for_clean_stop:
        # Stage a non-JAR temporary file first. Some hosts restart a failed
        # initialization immediately, leaving no time for an upload after exit.
        # Active files are untouched until the native stop/save is confirmed.
        print('Verified temporary upload; waiting for completed world/Ledger saves.',flush=True)
        deadline=time.monotonic()+300
        while True:
            try: confirm_stopped(sftp);break
            except RuntimeError:
                if time.monotonic()>=deadline:
                    sftp.remove(pending)
                    raise RuntimeError('No completed clean stop within five minutes; active jar unchanged') from None
                time.sleep(.1)
    # Hosting may automatically restart a failed startup while the upload runs.
    # Revalidate the completed stop before replacing any live files.
    try: confirm_stopped(sftp,recover_watchdog_crash,forced_stop_proof)
    except Exception:
        sftp.remove(pending)
        raise
    try:config_updated=update_pause_when_empty(sftp) if mod_id=='govnoshevanie2' else False
    except Exception:
        try:sftp.remove(pending)
        except Exception:pass
        raise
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
    print('Previous jar retained outside mods; worlds preserved.')
    if forced_stop_proof:
        print('Explicitly authorized forced-stop recovery: final world/Ledger saves were not completed.')
    if config_updated:print('Native empty-server pausing enabled; previous server.properties retained outside mods.')
    elif mod_id=='govnoshevanie2':print('Native empty-server pausing already enabled; server.properties unchanged.')

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar',type=Path,required=True)
    parser.add_argument('--mod-id',default='govnoshevanie2')
    parser.add_argument('--recover-watchdog-crash',action='store_true',
                        help='Recover a native watchdog crash only after verifying the process is offline in the hosting panel')
    parser.add_argument('--wait-for-clean-stop',action='store_true',
                        help='Stage a verified non-JAR upload, then replace only after a completed native stop/save')
    parser.add_argument('--forced-stop-proof',type=Path,
                        help='Fresh offline panel/log proof after an explicitly user-authorized forced stop')
    args=parser.parse_args()
    if not re.fullmatch('[a-z][a-z0-9_-]*',args.mod_id) or not args.jar.is_file() or args.jar.suffix!='.jar':
        parser.error('Expected an existing jar and a simple mod namespace')
    client=None
    try:
        client=connect()
        with client.open_sftp() as sftp:deploy(sftp,args.jar.resolve(),args.mod_id,args.recover_watchdog_crash,args.wait_for_clean_stop,args.forced_stop_proof)
    except Exception as error:
        # Never expose a transport exception or URL containing runtime credentials.
        print('Remote deployment failed:',str(error) if isinstance(error,RuntimeError) else type(error).__name__)
        raise SystemExit(1)
    finally:
        if client:client.close()
