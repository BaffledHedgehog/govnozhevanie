#!/usr/bin/env python3
"""Bounded Modrinth archive survey for additional natural feature sources.

Archives are opened as data only. Candidate archives are retained only when they
contain additive configured feature definitions. No downloaded code is executed.
"""
from __future__ import annotations
import argparse, hashlib, json, os, re, time, urllib.error, urllib.parse, urllib.request, zipfile
from pathlib import Path

API = 'https://api.modrinth.com/v2'
UA = 'GovnoshevanieNexusSourceResearch/1.0 (feature archive survey)'
MAX_FILE = 10 * 1024 * 1024
DEFAULT_TOTAL = 200 * 1024 * 1024
POSITIVE_TYPES = {'minecraft:tree','minecraft:ore','minecraft:simple_block','minecraft:random_patch','minecraft:flower','minecraft:huge_mushroom','minecraft:spring','minecraft:random_selector','minecraft:simple_random_selector','minecraft:decorated','minecraft:geode','minecraft:vegetation_patch','minecraft:waterlogged_vegetation_patch','minecraft:root_system','minecraft:random_boolean_selector','minecraft:random_selector'}
EXCLUDED_TERMS = re.compile(r'\b(disable|remove|remover|no[- ](?:more|spawn|ore|tree|flower|lichen|chorus)|nerf|less)\b', re.I)
NATURAL_TERMS = re.compile(r'\b(tree|forest|flora|flower|plant|cave|vegetation|biome|worldgen|ore|geode|rock|lichen|mushroom|root|bush|crystal|structure|ruin|village|dungeon)\b', re.I)

class BoundedResponseError(ValueError):
    def __init__(self, bound: int, read_bytes: int):
        super().__init__(f'response exceeds bound {bound}')
        self.read_bytes = read_bytes

def get(url: str, max_bytes: int = 20*1024*1024) -> bytes:
    req=urllib.request.Request(url, headers={'User-Agent':UA,'Accept':'application/json,application/octet-stream'})
    with urllib.request.urlopen(req,timeout=40) as r:
        declared=r.headers.get('Content-Length')
        if declared is not None:
            try:
                declared_size=int(declared)
                if declared_size>max_bytes: raise BoundedResponseError(max_bytes, 0)
            except ValueError:
                declared_size=None
        else:
            declared_size=None
        data=r.read(max_bytes)
        if declared_size is not None and len(data)!=declared_size:
            raise BoundedResponseError(max_bytes, len(data))
        if declared_size is None and len(data)==max_bytes:
            # At the boundary, conservatively reject without reading one byte
            # beyond the configured total-transfer budget.
            raise BoundedResponseError(max_bytes, len(data))
    return data

def api_json(path: str):
    return json.loads(get(API+path, 12*1024*1024).decode('utf-8'))

def resource_data(zf: zipfile.ZipFile):
    configured={}; placed={}; json_receipts=[]; malformed=[]
    for info in zf.infolist():
        p=info.filename
        m=re.fullmatch(r'data/([^/]+)/worldgen/(configured_feature|placed_feature)/(.+)\.json',p)
        if not m: continue
        if info.file_size>2*1024*1024: malformed.append({'path':p,'reason':'json-over-2mb'}); continue
        try: d=json.loads(zf.read(info).decode('utf-8'))
        except Exception as e: malformed.append({'path':p,'reason':f'invalid-json:{type(e).__name__}'}); continue
        if not isinstance(d,dict): malformed.append({'path':p,'reason':'json-root-not-object'}); continue
        rid=f'{m.group(1)}:{m.group(3).replace("/", "/")}'
        if m.group(2)=='configured_feature': configured[rid]=d
        else: placed[rid]=d
        json_receipts.append({'path':p,'id':rid,'kind':m.group(2)})
    additive=[]
    for rid,d in configured.items():
        typ=d.get('type')
        if typ not in POSITIVE_TYPES: continue
        # A non-vanilla feature ID is authored addition. Also accept vanilla-namespace
        # overrides only when their payload explicitly places non-vanilla blocks.
        serialized=json.dumps(d,separators=(',',':'))
        custom_blocks=bool(re.search(r'"(?:Name|name)"\s*:\s*"(?!minecraft:)[a-z0-9_.-]+:[a-z0-9_./-]+"',serialized))
        if not rid.startswith('minecraft:') or custom_blocks:
            additive.append({'id':rid,'type':typ,'custom_blocks':custom_blocks})
    return configured, placed, json_receipts, malformed, additive

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument('--workspace',type=Path,default=Path(__file__).resolve().parents[1])
    ap.add_argument('--max-projects',type=int,default=800)
    ap.add_argument('--max-archive-bytes',type=int,default=MAX_FILE)
    ap.add_argument('--max-total-bytes',type=int,default=DEFAULT_TOTAL)
    ap.add_argument('--pause',type=float,default=.25)
    ap.add_argument('--out',type=Path,default=Path('research/nexus-import/extra-feature-source-verified.json'))
    ap.add_argument('--archive-dir',type=Path,default=Path('.tools/nexus-source-research/batch-extra'))
    ap.add_argument('--exclude-ledger',type=Path,action='append',default=[],help='previous candidate ledger; all probed IDs are skipped')
    ap.add_argument('--prior-total-bytes',type=int,default=0,help='download bytes already spent by earlier runs')
    ap.add_argument('--include-described-natural',action='store_true',help='include untagged candidates with natural-worldgen terms in title/evidence')
    a=ap.parse_args(); root=a.workspace.resolve(); a.archive_dir=(root/a.archive_dir).resolve(); a.out=(root/a.out).resolve()
    ledger=json.loads((root/'research/nexus-import/feature-candidates.json').read_text(encoding='utf-8'))
    selected=json.loads((root/'research/nexus-import/selected-projects.json').read_text(encoding='utf-8'))['projects']
    supplemental=json.loads((root/'research/nexus-import/supplemental-projects.json').read_text(encoding='utf-8'))['projects']
    covered={str(x.get('modrinth_id','')).lower() for x in selected+supplemental}|{str(x.get('canonical_id','')).lower() for x in selected+supplemental}
    accepted=set()
    for p in (root/'.tools/nexus-source-research/native-accepted-v5/checkpoints').glob('*.json'):
        try: d=json.loads(p.read_text(encoding='utf-8'))['result']
        except Exception: continue
        if d.get('accepted_features',0)>0 or d.get('accepted_structures',0)>0: accepted.add(d['id'].split('-')[1].lower())
    # Canonical project IDs come from pinned Modrinth artifact URLs, not from
    # source/artifact hashes. Include prior catalogs so feature/structure roles
    # cannot silently duplicate one upstream project.
    for cp in (root/'.tools/nexus-source-research').rglob('catalog.json'):
        try: catalog=json.loads(cp.read_text(encoding='utf-8'))
        except Exception: continue
        for source in catalog.get('sources',[]) if isinstance(catalog,dict) else []:
            artifact_url=str(source.get('upstream_artifact_url','')) if isinstance(source,dict) else ''
            match=re.search(r'/data/([^/]+)/versions/',artifact_url,re.I)
            if match: accepted.add(match.group(1).lower())
    excluded_from_prior=set()
    for prior in a.exclude_ledger:
        prior_path=prior if prior.is_absolute() else root/prior
        try: pd=json.loads(prior_path.read_text(encoding='utf-8'))
        except Exception: continue
        excluded_from_prior.update(str(x.get('modrinth_id') or x.get('project_id') or x.get('canonical_id','')).lower()
                                   for x in pd.get('projects',[])+pd.get('skipped',[]))
    rows=[]; seen=set()
    for x in ledger['feature_candidates']:
        pid=str(x.get('canonical_id','')).lower()
        if not pid or pid in seen or pid in covered or pid in accepted or pid in excluded_from_prior: continue
        if x.get('status')!='candidate' or x.get('project_type') not in ('mod','datapack'): continue
        if 'worldgen' not in x.get('category_tags',[]) and not (a.include_described_natural and NATURAL_TERMS.search(x.get('title','')+' '+x.get('evidence',''))): continue
        seen.add(pid); rows.append(x)
    # Prefer plausible additive natural features; title wording is only a priority.
    rows.sort(key=lambda x:(bool(EXCLUDED_TERMS.search(x.get('title','')+' '+x.get('evidence',''))),not bool(NATURAL_TERMS.search(x.get('title','')+' '+x.get('evidence',''))),x.get('project_type')!='datapack',-int(x.get('downloads') or 0),x['canonical_id']))
    a.archive_dir.mkdir(parents=True,exist_ok=True); a.out.parent.mkdir(parents=True,exist_ok=True)
    records=[]; used=0; probed=0; skipped=[]
    def save_checkpoint(announce=False):
        out={'schema_version':1,'status':'archive-survey-in-progress','policy':{'archives_are_data_only':True,'max_file_bytes':a.max_archive_bytes,'max_incremental_download_bytes':a.max_total_bytes},'counts':{'candidate_rows':len(rows),'projects_probed':probed,'verified_additive_projects':len(records),'incremental_download_bytes':used,'prior_download_bytes':a.prior_total_bytes,'cumulative_download_bytes':a.prior_total_bytes+used,'skipped':len(skipped)},'projects':records,'skipped':skipped}
        (root/a.out).write_text(json.dumps(out,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')
        if announce: print(json.dumps(out['counts']),flush=True)
    starting_probed=0
    already_processed=set()
    if a.out.exists():
        try:
            existing=json.loads(a.out.read_text(encoding='utf-8'))
            records=list(existing.get('projects',[])); skipped=list(existing.get('skipped',[]))
            already_processed={str(x.get('modrinth_id') or x.get('project_id') or x.get('canonical_id','')).lower()
                               for x in records+skipped}
            used=int(existing.get('counts',{}).get('incremental_download_bytes',existing.get('counts',{}).get('download_bytes',0)))
            probed=int(existing.get('counts',{}).get('projects_probed',0))
            starting_probed=probed
            a.prior_total_bytes=max(a.prior_total_bytes,int(existing.get('counts',{}).get('prior_download_bytes',a.prior_total_bytes)))
        except Exception: pass
    remaining=[x for x in rows if x['canonical_id'].lower() not in already_processed]
    for x in remaining[:a.max_projects]:
        pid=x['canonical_id']; probed+=1
        if probed % 20 == 0: save_checkpoint(True)
        try:
            versions=api_json(f'/project/{urllib.parse.quote(pid)}/version')
            time.sleep(a.pause)
        except Exception as e:
            skipped.append({'project_id':pid,'title':x['title'],'reason':f'version_api:{type(e).__name__}'}); save_checkpoint(probed%20==0); continue
        picks=[]
        for v in versions:
            for f in v.get('files',[]):
                if f.get('primary') or not picks: picks.append((v,f))
                if f.get('primary'): break
            if picks: break
        if not picks:
            skipped.append({'project_id':pid,'title':x['title'],'reason':'no-version-artifact'}); save_checkpoint(probed%20==0); continue
        v,f=picks[0]; size=int(f.get('size') or 0); url=f.get('url')
        pin={'version_id':v.get('id'),'version_number':v.get('version_number'),'filename':f.get('filename'),'size_bytes':size,'sha256':(f.get('hashes') or {}).get('sha256'),'download_url':url}
        if not url or size<=0 or size>a.max_archive_bytes or used+size>a.max_total_bytes:
            skipped.append({'project_id':pid,'title':x['title'],'reason':'artifact-size-or-budget','artifact':pin}); save_checkpoint(probed%20==0); continue
        try: blob=get(url,min(a.max_archive_bytes,a.max_total_bytes-used))
        except Exception as e:
            transferred=int(getattr(e,'read_bytes',0)); used+=transferred
            skipped.append({'project_id':pid,'title':x['title'],'reason':f'download:{type(e).__name__}','download_bytes':transferred,'artifact':pin}); save_checkpoint(probed%20==0); continue
        used+=len(blob); sha=hashlib.sha256(blob).hexdigest()
        if pin['sha256'] and sha!=pin['sha256']:
            skipped.append({'project_id':pid,'title':x['title'],'reason':'sha256-mismatch','artifact':pin}); save_checkpoint(probed%20==0); continue
        try:
            import io
            zf=zipfile.ZipFile(io.BytesIO(blob)); configured,placed,receipts,malformed,additive=resource_data(zf)
        except Exception as e:
            skipped.append({'project_id':pid,'title':x['title'],'reason':f'archive:{type(e).__name__}','artifact':pin}); save_checkpoint(probed%20==0); continue
        if not additive:
            skipped.append({'project_id':pid,'title':x['title'],'reason':'no-additive-configured-feature','artifact':pin,'worldgen_json_count':len(receipts),'paths':[r['path'] for r in receipts[:80]],'malformed':malformed[:10]}); save_checkpoint(probed%20==0); continue
        local_id=f"modrinth-{pid.lower()}-{sha[:8]}"
        dest=a.archive_dir/(local_id+'.zip'); dest.write_bytes(blob)
        records.append({'canonical_id':pid,'modrinth_id':pid,'slug':x['slug'],'title':x['title'],'project_url':x['url'],'source_url':x.get('source_url'),'license':x.get('license'),'license_id':None,'artifact':{**pin,'sha256':sha,'local_path':str(dest.relative_to(root))},'authors':[],'project_type':x.get('project_type'),'status':'source-verified-candidate','roles':['feature'],'evidence':{'configured_feature_count':len(configured),'placed_feature_count':len(placed),'additive_configured_features':additive,'json_paths':[r['path'] for r in receipts],'malformed':malformed}})
        time.sleep(a.pause)
        save_checkpoint(probed%20==0)
    out={'schema_version':1,'status':'archive-survey-complete','policy':{'archives_are_data_only':True,'max_file_bytes':a.max_archive_bytes,'max_incremental_download_bytes':a.max_total_bytes},'counts':{'candidate_rows':len(rows),'projects_probed':probed,'this_run_projects_probed':probed-starting_probed,'verified_additive_projects':len(records),'incremental_download_bytes':used,'prior_download_bytes':a.prior_total_bytes,'cumulative_download_bytes':a.prior_total_bytes+used,'skipped':len(skipped)},'projects':records,'skipped':skipped}
    (root/a.out).write_text(json.dumps(out,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')
    print(json.dumps(out['counts']))
if __name__=='__main__': main()
