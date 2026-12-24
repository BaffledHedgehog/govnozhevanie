import json
import re
import time
import urllib.parse
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "research" / "nexus-import" / "feature-candidates.json"
UA = "GovnoshevanieNexusFeatureResearch/1.0 (metadata survey)"
TERMS = ["worldgen trees", "worldgen plants", "worldgen cave", "worldgen geology",
         "world generation flora", "biome vegetation", "custom trees", "cave generation",
         "ore generation", "geological features", "forest generation", "worldgen datapack",
         "plants spawn biomes", "fallen trees worldgen", "mushroom generation"]
TERMS += ["trees", "plants", "flowers", "flora", "vegetation", "caves", "ores",
          "geology", "biomes", "mushrooms", "coral", "aquatic plants", "boulders",
          "roots", "shrubs", "crystals", "forests", "tree generation", "cave biomes",
          "ore veins", "plants world generation", "natural decoration", "fallen logs",
          "giant trees", "stone formations", "stalactites", "underwater generation",
          "nether vegetation", "end vegetation", "geode generation", "river plants",
          "desert plants", "swamp plants", "custom biome vegetation", "tree features",
          "worldgen feature", "world generation mod", "datapack trees", "datapack plants"]
POS = re.compile(r"tree|plant|flora|flower|vegetation|forest|cave|ore|geolog|crystal|mushroom|coral|bush|shrub|feature|world.?gen|biome|rock|boulder|root|fung|aquatic|underwater", re.I)
NEG = re.compile(r"shader|resource pack|map art|pregenerat|performance|world.?gen info|viewer|fix(es)? custom world generation|terrain only|noise settings only", re.I)

def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.load(r)

def main():
    found = {}
    searches = []
    for term in TERMS:
        for typ in ("mod", "datapack"):
            facet = urllib.parse.quote(json.dumps([[f"project_type:{typ}"]], separators=(",", ":")))
            q = urllib.parse.quote(term)
            url = f"https://api.modrinth.com/v2/search?query={q}&facets={facet}&limit=100&index=relevance"
            try:
                result = get(url)
                searches.append({"query": term, "type": typ, "total_hits": result.get("total_hits", 0), "returned": len(result.get("hits", []))})
                for p in result.get("hits", []):
                    title = p.get("title", "")
                    desc = p.get("description", "")
                    text = f"{title} {desc}"
                    if not POS.search(text) or NEG.search(text):
                        continue
                    slug = p.get("slug") or p.get("project_id")
                    if not slug:
                        continue
                    found[p["project_id"]] = {
                        "canonical_id": p["project_id"], "slug": slug,
                        "url": f"https://modrinth.com/{typ}/{slug}", "title": title,
                        "license": p.get("license") or "unknown",
                        "source_url": p.get("source_url"), "version_or_artifact_pin": None,
                        "evidence_classification": "metadata-description-candidate",
                        "evidence": desc[:800], "category_tags": p.get("categories", []),
                        "project_type": typ, "downloads": p.get("downloads", 0),
                        "status": "candidate"
                    }
                time.sleep(.15)
            except Exception as e:
                searches.append({"query": term, "type": typ, "error": str(e)})
    rows = sorted(found.values(), key=lambda x: (-x["downloads"], x["canonical_id"]))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({"source": "Modrinth v2 search API", "survey_queries": searches,
                               "unique_project_count": len(rows), "feature_candidates": rows},
                              ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"unique projects: {len(rows)}; wrote {OUT}")
    print("\n".join(f'{r["canonical_id"]} | {r["license"]} | {r["title"]}' for r in rows[:20]))

if __name__ == "__main__":
    main()
