"""Run the production native loot path for forty depth-sixty relic qualities."""
from pathlib import Path
import sys

root = Path(__file__).resolve().parents[1]
runner = root / 'scripts/check-content-edges.py'
source = runner.read_text(encoding='utf-8')
source = source.replace("entry={", "entry={'relic-quality':'NexusRelicQualityProbe',", 1)
source = source.replace("if mode=='relic-examples':sources.append(ROOT/'scripts/java/NexusRelicExamplesContext.java')",
    "if mode=='relic-examples':sources.append(ROOT/'scripts/java/NexusRelicExamplesContext.java')\n"
    "if mode=='relic-quality':sources.extend(ROOT/'scripts/java'/name for name in ('NexusRelicExamplesProbe.java','NexusRelicExamplesContext.java'))")
source = source.replace("if mode=='relic-examples' else 'surveillance", "if mode in ('relic-examples','relic-quality') else 'surveillance", 1)
sys.argv = [str(runner), 'relic-quality', *sys.argv[1:]]
exec(compile(source, str(runner), 'exec'), {'__file__': str(runner), '__name__': '__main__'})
