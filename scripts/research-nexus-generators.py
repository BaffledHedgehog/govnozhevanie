"""Bounded primary-source discovery; downloads metadata, never executable mod files."""
from pathlib import Path
import json,time,urllib.parse,urllib.request,sys

ROOT=Path(__file__).resolve().parents[1]
WORK=ROOT/'.tools/nexus-research';WORK.mkdir(parents=True,exist_ok=True)
facets=json.dumps([['project_type:mod','project_type:datapack'],['categories:worldgen']],separators=(',',':'))
found={}
if '--details' in sys.argv:
    rows=json.loads((WORK/'candidates.json').read_text(encoding='utf8'))
    with (WORK/'details.jsonl').open('w',encoding='utf8') as output:
        for offset in range(0,len(rows),100):
            ids=json.dumps([row['project_id'] for row in rows[offset:offset+100]],separators=(',',':'))
            url='https://api.modrinth.com/v2/projects?'+urllib.parse.urlencode({'ids':ids})
            req=urllib.request.Request(url,headers={'User-Agent':'Govnoshevanie2-WorldgenResearch/1.0'})
            with urllib.request.urlopen(req,timeout=20) as response:data=json.load(response)
            for row in data:
                kept={k:row.get(k) for k in ('id','slug','title','description','source_url','license')}
                kept['body']=row.get('body','')[:16000]
                output.write(json.dumps(kept,ensure_ascii=False)+'\n')
            output.flush();print(json.dumps({'details_batch':offset,'projects':len(data)}),flush=True)
    raise SystemExit(0)
queries=('terrain','world generation','floating islands','dimension','caves','world preset','worldgen','fractal','spiral','amplified','skygrid','mountains')
for query in queries:
    url='https://api.modrinth.com/v2/search?'+urllib.parse.urlencode({'query':query,'facets':facets,'limit':100,'index':'relevance'})
    req=urllib.request.Request(url,headers={'User-Agent':'Govnoshevanie2-WorldgenResearch/1.0'})
    with urllib.request.urlopen(req,timeout=20) as response:data=json.load(response)
    for row in data['hits']:
        pid=row['project_id']
        if pid not in found:
            found[pid]={k:row.get(k) for k in ('project_id','slug','title','description','project_type','categories','downloads')}
            found[pid]['url']='https://modrinth.com/project/'+row['slug']
            found[pid]['queries']=[query]
        else:found[pid]['queries'].append(query)
    (WORK/'candidates.json').write_text(json.dumps(list(found.values()),ensure_ascii=False,indent=2)+'\n',encoding='utf8')
    print(json.dumps({'query':query,'hits':len(data['hits']),'unique_candidates':len(found)}),flush=True)
    time.sleep(.15)
print('Saved primary-source candidate metadata:',len(found),flush=True)
