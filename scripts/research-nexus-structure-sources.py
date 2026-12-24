"""Bounded, read-only archive audit for Modrinth structure/worldgen candidates.
Downloads only archive bytes in memory, never extracts or executes files.
"""
import hashlib,json,pathlib,time,urllib.parse,urllib.request,zipfile,io,sys
ROOT=pathlib.Path(__file__).resolve().parents[1]
CAT=ROOT/'research/nexus-import/structure-candidates.json'
DISC=ROOT/'research/nexus-import/structure-modrinth-discovery.json'
OUT=ROOT/'research/nexus-import/structure-artifact-audit.json'
SIZE_PATH=ROOT/'research/nexus-import/structure-pending-sizes.json'
MAX_FILE=10_000_000; MAX_TOTAL=1_200_000_000; TARGET=int(sys.argv[1]) if len(sys.argv)>1 else 100
HEAD={'User-Agent':'GovnoshevanieNexusResearch/1.0 (read-only structure archive audit)'}

def get(url):
 req=urllib.request.Request(url,headers=HEAD)
 with urllib.request.urlopen(req,timeout=30) as r: return r.read()
def jsonget(url): return json.loads(get(url))
def licenseid(x):
 l=x.get('license') or {}; return l.get('id','') if isinstance(l,dict) else str(l)
def relevant(x):
 t=(x.get('title','')+' '+(x.get('description') or '')).lower()
 words=('structure','dungeon','village','ruin','building','tower','temple','castle','ship','monument','settlement','house','outpost','fortress','city','crypt','tomb','cave','well','camp','shrine','stronghold')
 return any(w in t for w in words) and not any(w in t[:250] for w in ('optimizer','structure pool api','structure layout optimizer','compat datapack','compatibility datapack'))

j=json.loads(DISC.read_text(encoding='utf-8')); candidates=list(j['candidates'])
# Bias the audit toward permissively licensed projects, then other license categories.
rank={'MIT':0,'CC0-1.0':1,'Apache-2.0':2,'BSD-3-Clause':3,'CC-BY-4.0':4,'LGPL-3.0-only':5,'GPL-3.0-only':6}
sizes=json.loads(SIZE_PATH.read_text(encoding='utf-8')) if SIZE_PATH.exists() else {'results':[]}
extra=ROOT/'research/nexus-import/structure-nonworldgen-pending-sizes.json'
if extra.exists(): sizes['results']+=json.loads(extra.read_text(encoding='utf-8'))['results']
size_by_id={str(r['project_id']):r.get('size') for r in sizes['results']}
candidates.sort(key=lambda x:(size_by_id.get(str(x['project_id']),1_000_000_000),rank.get(licenseid(x),20),-int(x.get('downloads') or 0),x['canonical_id']))
previous=json.loads(OUT.read_text(encoding='utf-8')) if OUT.exists() else {'audits':[],'archives_downloaded_bytes':0}
audit=list(previous.get('audits',[])); seen={r.get('canonical_id') for r in audit}; spent=sum(int(r.get('artifact_bytes') or 0) for r in audit)+20_275_282 # include all unique archives and separately re-read shortlist
for x in candidates:
 if sum(bool(r.get('archive_inspected')) for r in audit)>=TARGET or spent>=MAX_TOTAL: break
 if x['canonical_id'] in seen: continue
 pid=x['project_id']
 row={'canonical_id':x['canonical_id'],'title':x['title'],'project_url':x['url'],'source_url':x.get('source_url'),'license_id':licenseid(x),'license_evidence_url':(x.get('license') or {}).get('url') if isinstance(x.get('license'),dict) else None,'archive_inspected':False}
 try:
  vs=jsonget('https://api.modrinth.com/v2/project/'+pid+'/version')
  if not vs: row['error']='no versions'; audit.append(row); continue
  # Test newest version per listed MC version so broad legacy current listings do not exclude the project.
  targetv=next((v for v in vs if ('26.3' in v.get('game_versions',[]) or '1.21.1' in v.get('game_versions',[]) or '1.21' in v.get('game_versions',[]))),vs[0])
  fs=targetv.get('files',[]); f=next((z for z in fs if z.get('primary')),fs[0] if fs else None)
  if not f: row['error']='no files'; audit.append(row); continue
  row.update({'version_id':targetv['id'],'version_number':targetv.get('version_number'),'artifact_url':f['url'],'declared_bytes':f.get('size')})
  if int(f.get('size') or 0)>MAX_FILE: row['status']='skipped_over_10MB'; audit.append(row); continue
  b=get(f['url'])
  if len(b)>MAX_FILE or spent+len(b)>MAX_TOTAL: row['status']='skipped_actual_size_or_total_limit'; audit.append(row); continue
  spent+=len(b); row['artifact_bytes']=len(b); row['sha256']=hashlib.sha256(b).hexdigest()
  try:
   z=zipfile.ZipFile(io.BytesIO(b)); names=z.namelist()
   nbt=[n for n in names if n.lower().endswith('.nbt')]
   wg=[n for n in names if n.lower().endswith('.json') and ('/worldgen/structure/' in n.lower() or '/worldgen/template_pool/' in n.lower() or '/worldgen/structure_set/' in n.lower())]
   root=[n for n in names if n.lower().endswith('.json') and '/worldgen/structure/' in n.lower() and '/tags/' not in n.lower() and not n.lower().startswith('data/minecraft/')]
   licenames=[n for n in names if n.split('/')[-1].lower() in ('license','license.txt','license.md','copying')]
   row.update({'archive_inspected':True,'template_nbt_count':len(nbt),'template_nbt_samples':nbt[:10],'worldgen_json_count':len(wg),'worldgen_json_samples':wg[:15],'custom_root_structure_json_count':len(root),'custom_root_structure_json_samples':root[:20],'embedded_license_paths':licenames[:10],'status':'actual_custom_structure_definition' if root else ('template_or_worldgen_assets_only' if nbt or wg else 'false_positive_no_structure_files')})
  except Exception as e: row.update({'archive_inspected':True,'status':'not_zip_or_bad_archive','error':str(e)[:200]})
  audit.append(row); print(f"{len(audit):03d}/{TARGET} {row['status']} {x['canonical_id']} {len(b)} bytes NBT={row.get('template_nbt_count',0)} WG={row.get('worldgen_json_count',0)}",flush=True)
 except Exception as e:
  row['error']=repr(e)[:240]; row['status']='request_error'; audit.append(row); print('ERROR',pid,row['error'],flush=True)
 time.sleep(.2)
def is_custom_root_positive(x):
 paths=x.get('custom_root_structure_json_samples') or x.get('worldgen_json_samples',[])
 return bool(x.get('archive_inspected')) and any(n.lower().endswith('.json') and '/worldgen/structure/' in n.lower() and '/tags/' not in n.lower() and not n.lower().startswith('data/minecraft/') for n in paths)

result={'scope':'Modrinth worldgen-category candidates with structure-related project text','target_successful_archive_inspections':TARGET,'records_total':len(audit),'successful_archive_inspections':sum(bool(x.get('archive_inspected')) for x in audit),'archives_downloaded_bytes_including_shortlist_reread':spent,'per_archive_limit':MAX_FILE,'total_download_limit':MAX_TOTAL,'extraction':'ZIP directory inspection only; no files extracted, NBT parsed, or code executed','actual_structure_positive_definition':'At least one custom-namespace data/<namespace>/worldgen/structure/*.json root definition, excluding tags and minecraft vanilla override JSON. NBT-only / pools-only / structure-set-only / compat packs are not counted as positive structure projects.','actual_structure_positive_count':sum(is_custom_root_positive(x) for x in audit),'false_positive_archive_inspections':[x for x in audit if x.get('archive_inspected') and not is_custom_root_positive(x)],'positive_candidates':[x for x in audit if is_custom_root_positive(x)],'audits':audit}
OUT.write_text(json.dumps(result,ensure_ascii=False,indent=2)+'\n',encoding='utf-8');print('WROTE',OUT,'records',len(audit),'downloaded',spent,flush=True)
