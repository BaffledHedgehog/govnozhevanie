"""Validate research provenance and compile the immutable native geometry table."""
from pathlib import Path
import argparse,json,re,urllib.parse

ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('--output',type=Path,required=True)
parser.add_argument('--catalogue',type=Path);args=parser.parse_args()
rows=[]
for suffix in ('a','b'):
    path=ROOT/f'src/main/resources/govnoshevanie2/nexus_project_geometry_{suffix}.json'
    data=json.loads(path.read_text(encoding='utf8'))
    if not isinstance(data,list) or len(data)!=100:raise ValueError(f'{path.name}: expected 100 reviewed sources')
    rows+=data
def source_key(row):
    url=urllib.parse.urlparse(row['url']);parts=url.path.strip('/').split('/')
    return ('modrinth',parts[-1].lower()) if url.hostname=='modrinth.com' else (url.hostname,url.path.rstrip('/').lower())
if len({r['id'] for r in rows})!=200 or len({source_key(r) for r in rows})!=200:raise ValueError('Duplicate generator sources')
compiled=[]
for r in sorted(rows,key=lambda r:r['id']):
    if not re.fullmatch('[a-z0-9][a-z0-9_.-]*',r['id']):raise ValueError('Invalid source ID: '+r['id'])
    if not r['url'].startswith('https://') or not all(r.get(k) for k in ('title','source_note','adaptation')):raise ValueError('Missing source provenance')
    text=r['adaptation']
    if '\ufffd' in text or '\u0420\u00a0' in text or any(0x80<=ord(c)<=0x9f for c in text):raise ValueError('Corrupt UTF-8 adaptation text: '+r['id'])
    values=[r['id'],r['base'],r['warp'],r['detail'],r['frequency'],r['vertical_scale'],r['amplitude'],r['blend']]
    line='\t'.join(map(str,values))
    if '\n' in line or '\r' in line:raise ValueError('Invalid geometry row')
    compiled.append(line)
args.output.parent.mkdir(parents=True,exist_ok=True)
args.output.write_text('# Nexus source geometry catalogue v1; order and definitions are persistent world-generation data.\n'+'\n'.join(compiled)+'\n',encoding='utf8')
if args.catalogue:
    def cell(value):return str(value).replace('|','\\|').replace('\n',' ')
    lines=['# Nexus generator sources','',
        'The 200 entries below are independently sourced geometric inspirations. '
        'Their native recipes combine existing bounded density fields, coordinate warps '
        'and constructive solid geometry. They do not port whole mods, external assets, '
        'AI models or every feature of the referenced generators. Palette-only changes '
        'are excluded. The source note records what the author describes; the adaptation '
        'column records what this implementation uses.','',
        'The sorted v1 runtime table is persistent generation data. Do not reorder or '
        'change its definitions for saved worlds without a new catalogue version.','',
        '| Source | Documented geometry | Native adaptation | Field / warp / detail |',
        '| --- | --- | --- | --- |']
    for r in sorted(rows,key=lambda r:r['id']):
        lines.append('| ['+cell(r['title'])+']('+r['url']+') | '+cell(r['source_note'])+' | '
            +cell(r['adaptation'])+' | `'+r['base']+' / '+r['warp']+' / '+r['detail']+'` |')
    args.catalogue.parent.mkdir(parents=True,exist_ok=True)
    args.catalogue.write_text('\n'.join(lines)+'\n',encoding='utf8')
print('Nexus source geometry: 200 unique source projects compiled',flush=True)
