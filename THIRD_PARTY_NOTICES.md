# Third-party notices

The Moddy mod bundles the components below. Each keeps its own license, and each license's full
text is in [`third_party/`](third_party/), which every jar also carries at `META-INF/third_party/`.
Audited 2026-11-16; re-checked 2026-11-20 against the versions inside a built jar
(`META-INF/jarjar/metadata.json`, the vendored CBScript compiler) and the license each project publishes at that
version.

| Component | How Moddy uses it | License | Notice obligations |
|---|---|---|---|
| **CBScript** by SethBling (https://github.com/SethBling/cbscript), via Moddy's fork `jivinstev/moddy-cbscript` | compiled into the jar: the fork's Java port of the compiler, vendored at `third_party/moddy-cbscript/` (its commit in `tools/cbscript.SOURCE`) | **No open-source license.** Used in Moddy and modified for it **with the author's permission** (verbal, November 2026). The original code remains the copyright of its author. Moddy's own changes in the fork are MPL-2.0. | Credit the author; carry the fork's `NOTICE`: `licenses/cbscript.NOTICE.txt` and `META-INF/third_party/moddy-cbscript/` in the jar. |
| fdlibm (Sun Microsystems, "SunPro"): the formulas the CBScript compiler's `sinh`, `cosh` and `tanh` follow (`py/FdHyp.java`; no fdlibm code is copied, and no C library code of any kind) | compiled into the jar, inside the CBScript compiler | fdlibm's notice: "Permission to use, copy, modify, and distribute this software is freely granted, provided that this notice is preserved." | Preserve the notice: in `FdHyp.java`, `third_party/fdlibm.NOTICE.txt`, `licenses/cbscript.NOTICE.txt` and the fork's `THIRD_PARTY.md`. |
| TwelveMonkeys ImageIO 3.15.3 (`imageio-webp` and its `common-*` / `imageio-core` / `imageio-metadata` dependencies) | bundled (jarJar) | BSD-3-Clause (its POM and `LICENSE.txt` at tag `twelvemonkeys-3.15.3`) | Keep the copyright notice and license text: `licenses/twelvemonkeys.LICENSE.txt` in the jar. |
| ONNX Runtime 1.31.1 (Java) by Microsoft (the version the jar nests; the build compiles against 1.32.0, also MIT) | bundled (jarJar; natives for Windows x64, macOS arm64, Linux x64 and arm64 — no Intel-Mac native) | MIT (its POM and the 1.31.1 release's `LICENSE`) | Keep the MIT notice (`apprentice/onnxruntime.NOTICE.txt`) and the nested jar's own `ThirdPartyNotices.txt` (protobuf, zlib, Intel MKL and others), copied to `third_party/`. |
| all-MiniLM-L6-v2 (sentence-transformers), as ONNX | **bundled in the store jar** (`apprentice/model/`, D13; built by `tools/store-release.sh`), copied to the game folder at first start, never downloaded by the mod | Apache-2.0 (model card, read 2026-11-16; the files are sha-pinned and unchanged since); its base, MiniLM-L6-H384-uncased (Microsoft), MIT | Attribution and the Apache-2.0 text: `apprentice/sentence-model.NOTICE.txt` and `apprentice/sentence-model.LICENSE.txt`. |
| SCOWL word list (Kevin Atkinson), Debian `wamerican-small` 2020.12.07 (the 3–12-letter lower-case words, identical to that package's list) | bundled (`apprentice/english-words.txt`) | SCOWL's permissive license, which includes the Ispell (BSD-style) and other notices | Keep `apprentice/english-words.NOTICE.txt`, which reproduces Debian's copyright file in full (until 2026-11-20 it stopped short of the Ispell notice). |
| Ports in the detailed-creature maker (`species/mesh/`): scipy (`cKDTree`, ndimage's feature transform and uniform filter, `kmeans2`), scikit-image (Lee 3D thinning), numpy (`aquicksort_`, the MT19937 and PCG64 generators), trimesh (`subdivide_to_size`) and the `transformations.py` it bundles, Fast-Quadric-Mesh-Simplification, LLVM libc++ (`nth_element`) | compiled into the jar (Java ports; no library is bundled) | BSD-3-Clause (scipy, scikit-image, numpy, MT19937, `transformations.py`); MIT (trimesh, PCG64, Fast-Quadric-Mesh-Simplification); Apache-2.0 with the LLVM exception (libc++) | Keep each notice: in the ported files' headers and `third_party/mesh-*.LICENSE.txt` (`META-INF/third_party/` in the jar). |

**Not shipped in the public mod**: GeckoLib (disabled, `uses_geckolib=false`); the private world's
starter island (BPR02's SkyBlock, MIT) and the SkyBlock datapacks, which stay in the private
repository.

**Minecraft** and its assets are © Mojang. Moddy contains no Minecraft code or textures. A
2026-11-16 check found none of the 574 shipped images to be a copy of any of 1.21.8's 3,261 vanilla
textures.
