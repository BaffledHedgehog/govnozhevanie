# Authored Nexus features and structures

The prepared local library contains 1,000 distinct native-accepted upstream
projects: 8,034 placed features and 3,792 structure definitions. There are 625
projects with accepted features and 524 with accepted structures. The constructive
assignment in `research/nexus-import/native-project-selection.json` gives exactly
500 feature projects and 500 other structure projects, without counting one
project twice. A project may contribute both kinds to runtime generation.

Native acceptance means at least one compatible definition from the project;
unsupported definitions remain in rejection reports. Search hits, archive
inspections, accepted definitions and physically placed content are different
counts. Candidate/reserve ledgers are not included in the 1,000-project total.
Per-source native audits and the installed-library world lifecycle test are in
`validation/`; a codec check alone is not a client-rendering test.

## Runtime

New profile version 3 selects up to 16 feature projects and 8 structure projects
with independent seeded streams. A selected project contributes up to four
features and two structures, subject to world budgets of 48 features and 16
structures. Each biome receives a stable subset of these features. Existing
native Minecraft generation remains available. The old procedural geometric
cave decorations and room complexes enter approximately 5% of new world pools.
Profiles 1 and 2 retain their former behavior.

The compiler reads a small index first and opens only selected project payloads.
All decoding, dependency checks and template upgrades happen at dimension
creation. Chunk workers use the resulting native immutable generation data;
they do not read project archives, access the network, or scan the catalogue.

Compiled registry entries, templates, upstream revisions, payload hashes,
accepted counts and bounded rejection reasons are saved in the normal Nexus
definitions. Opening saved dimensions restores those definitions instead of
reselecting content from the current catalogue. Removing a local source pack
does not remove content from saved dimensions.

## Data locations

The optional local catalogue is
`server/config/govnoshevanie2/nexus-import/catalog.json` when running the normal
development server. A bundled catalogue, when present, lives under
`govnoshevanie2/nexus_sources/` in the mod resources. An explicit local catalogue
replaces the bundled catalogue. Source assets and downloaded archives kept for
personal experiments are ignored by Git; the importer, research receipts and
validation reports are source files.

The prepared source library is a separate deployment input. Copy its catalogue
and indexed payload files to the server's `config/govnoshevanie2/nexus-import/`
directory together. `scripts/package-nexus-source-library.py` creates a bounded,
hash-verified archive containing exactly those files. Its optional `workspace/`
prefix is for the private laptop recovery kit. The archive contains no game
worlds, deployment credentials, downloaded mods or unrelated configuration.

The index has schema 1 and one entry per canonical upstream project:

```json
{
  "schema": 1,
  "native_data_version": 5023,
  "sources": [{
    "id": "example-project",
    "title": "Example project",
    "url": "https://example.org/project",
    "license": "MIT",
    "revision": "immutable-upstream-revision",
    "archive_sha256": "original-archive-sha256",
    "asset": "example-project.json",
    "sha256": "exact-payload-file-sha256",
    "features": 12,
    "structures": 3
  }]
}
```

The native audit writes `native_data_version` for its running Minecraft build;
normal world creation rejects an unprepared or mismatched catalogue. The number
in the example is the tested 26.3 version, not a value to copy across updates.

The referenced payload contains inline placed-feature definitions and complete
structure dependency graphs. A jigsaw graph includes its root definition,
template NBT, template pools and processors. Pool discovery also follows
references inside jigsaw block NBT. Pieces are not counted as separate source
projects or separate complete structures.

## Offline import and validation

`scripts/import-nexus-source-packs.py` reads pinned ZIP/JAR files as data. It does
not execute downloaded mods, scripts or datapack functions. It understands both
legacy and current resource paths, recursively closes feature references and
follows jigsaw connections. It requires the development Python `nbtlib` package.
Output bytes are canonical UTF-8 and are hashed after writing, including on
Windows. A modified payload is rejected unless the index is updated with its
actual hash.

The native compiler handles explicit older JSON schema conversions, then uses
the running 26.3 codecs. Structure NBT passes through the native DataFixer during
offline preparation and through the current block-state parser during compilation. Pure NBT upgrades
run on one worker, with codecs and registry operations kept on the server thread.
The prepared catalogue stores the current-version NBT; ordinary dimension
creation never performs legacy structure upgrades. Native structure graphs
retain authored templates and connections; they are not replaced with generic generated rooms. A complete
graph is checked before its definitions are added. Missing dependencies,
unavailable custom feature implementations, invalid state indices, unknown
blocks/entities and excessive footprints are recorded as rejected content.

Explicit block/pool repairs belong to a source adapter. Unknown external chest
loot tables use the dimension's own loot tables, which include Nexus relics.
Missing inventory items have a usable vanilla material fallback. Native loot
tables remain intact. Datapack commands are not executed; command-block commands
are disabled during adaptation.

An explicit source adapter may also list `standalone_templates` (at most 16).
Each entry names an inspected template ID, its evidence, and whether it is a
complete building or an adapted building component. Unreviewed orphan templates
are never automatically promoted to structures. The importer wraps these
buildings in a native depth-zero jigsaw root. An explicitly reviewed component
can bake connector blocks to their authored `final_state`; unsupported block-NBT
suffixes are rejected rather than discarded. This preserves the building, but
does not claim to reproduce its original multi-piece settlement or custom code.
The resulting graph still requires the same native codec and NBT audit.

Source payloads have a 16 MB input limit, the index a 4 MB limit, and individual
NBT decoding an 8 MB native allocation budget. Imported templates fit a 96 by
128 by 96 bound, at most 262,144 cells; graph templates and native structure
reference distances are bounded separately. Decoded template allocations are
limited to 32 MB per graph and 96 MB per new dimension. Absolute feature heights
are rebased from the source world span to the Nexus build bounds at dimension
creation. These are execution budgets, not claims of universal source-format
compatibility.

`scripts/check-nexus-source-imports.py` starts two serial native server checks:
creation and cold-JVM restore. It checks actual codec acceptance, source receipts,
template persistence, tampered hashes and missing dependencies. A codec test
does not establish visual placement or client rendering; those require separate
placement/client checks.

`scripts/check-nexus-catalog-audit.py` audits a prepared catalogue through the
native codecs in bounded tick batches. It uses private compiler instances and
checks that server registries remain unchanged. Its output catalogue includes
only accepted definitions with exact payload hashes; its reports distinguish
accepted projects from projects accepted for their assigned feature/structure
role. Source tag expansion and material substitutions are explicit import steps,
not changes to global Minecraft block tags. Per-source checkpoints bind the
input pins, tested mod hash and validator fingerprint; only matching checkpoints
resume. A bounded disk cache retains pure upgraded templates across audit runs
and never contains dimension-specific IDs or loot substitutions.

`scripts/check-content-edges.py nexus-import-world-cycle` checks real FULL chunk
generation, opening a second registry batch, normal dimension unload, reopening
the first dimension, biome holder identity and template-cache cleanup. This is
a server lifecycle check; it does not assert client rendering.

## Provenance

Keep the upstream title, author/source link, immutable artifact version, archive
hash and license evidence with each project. Several packs are suitable only
for separately downloaded local experiments; do not silently bundle those in
the repository. Modified third-party structures retain their provenance.
See `research/nexus-import/` for the discovery ledgers, archive evidence and
source notices. License metadata alone is distinguished from an inspected
license file.
