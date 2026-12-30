# Third-party files

Every committed file that carries a copyright that is not ours, or is copied from someone else's work, has a row here:
where it came from, its licence and why it is here. `tools/licence-scan.py --tree` (CI and Gate A) fails a foreign
copyright in a file with no row, a row that matches no tracked file, and a licence that is not on the allow-list in
`tools/licence-rules.json` (see "Third-party code and text" in [CLAUDE.md](CLAUDE.md)). A path may be a glob. A
licence that reads `PENDING #<issue>` is a decision held for the owner: the scan prints it and passes.
`PERMISSION <name>` would mean code its author lets us use without an open-source licence, recorded in the rules'
`permissions`; none is recorded yet.

What the jar SHIPS from others, and what each component requires, is [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md);
`./gradlew licenceCheck` (part of `check`, so of `build`) checks every library nested in the jar's `META-INF/jarjar/`.

| file | source | licence | why |
|---|---|---|---|
| `gradlew` | Gradle wrapper script, github.com/gradle/gradle | Apache-2.0 | the build's wrapper |
| `gradlew.bat` | Gradle wrapper script, github.com/gradle/gradle | Apache-2.0 | the build's wrapper on Windows |
| `gradle/wrapper/gradle-wrapper.jar` | Gradle wrapper, github.com/gradle/gradle | Apache-2.0 | downloads the pinned Gradle |
| `third_party/twelvemonkeys-3.15.3.LICENSE.txt` | TwelveMonkeys ImageIO 3.15.3, its `LICENSE.txt` | BSD-3-Clause | the licence text of the WebP decoder the jar nests |
| `src/main/resources/licenses/twelvemonkeys.LICENSE.txt` | the same text, carried in the jar | BSD-3-Clause | the licence travels with the library |
| `third_party/onnxruntime-1.31.1.LICENSE.txt` | ONNX Runtime 1.31.1 (Microsoft), its `LICENSE` | MIT | the licence text of the runtime the jar nests |
| `src/main/resources/apprentice/onnxruntime.NOTICE.txt` | ONNX Runtime's MIT notice, carried in the jar | MIT | the notice travels with the library |
| `third_party/onnxruntime-1.31.1.ThirdPartyNotices.txt` | the notices ONNX Runtime 1.31.1 ships for what it includes | PENDING #142 | names components under licences off the list (Intel Simplified Software License, Boost); whether the nested CPU build contains them is unconfirmed |
| `third_party/all-MiniLM-L6-v2.Apache-2.0.txt` | all-MiniLM-L6-v2 (sentence-transformers), the Apache-2.0 text | Apache-2.0 | the Apprentice's sentence model, in the store jar |
| `src/main/resources/apprentice/sentence-model.*.txt` | that model's licence and attribution, carried in the jar | Apache-2.0 | the notice travels with the model |
| `third_party/MiniLM-L6-H384-uncased.MIT.txt` | MiniLM-L6-H384-uncased (Microsoft), the model's base | MIT | the base model's licence |
| `third_party/moddy-cbscript/*` | CBScript by SethBling, via Moddy's fork moddy-cbscript: its Java port, vendored at the commit in `tools/cbscript.SOURCE` (sources, parser tables, `Scripts/*.cblib` libraries, lessons, `LICENSE`, `NOTICE.md`, `THIRD_PARTY.md`) | PERMISSION cbscript | the datapack compiler, compiled into the jar; no open-source licence, used with the author's written permission, held by the maintainer; Moddy's changes MPL-2.0 |
| `third_party/moddy-cbscript/src/main/java/com/moddingfromamod/cbscript/py/FdHyp.java` | fdlibm (Sun Microsystems) e_sinh.c/e_cosh.c/s_tanh.c: formulas followed, no code copied; reproduces fdlibm's notice | SunPro | the compiler's compile-time `sinh`, `cosh`, `tanh` |
| `third_party/moddy-cbscript/THIRD_PARTY.md` | the fork's own register; quotes fdlibm's notice (Sun Microsystems) | SunPro | the notice travels with the compiler |
| `third_party/fdlibm.NOTICE.txt` | fdlibm's notice (Sun Microsystems), in full | SunPro | the notice for FdHyp's formulas, carried in the jar's `META-INF/third_party/` |
| `src/main/java/com/moddingfromamod/species/mesh/MeshSimplify.java` | a Java port of `Simplify.h`, github.com/sp4cerat/Fast-Quadric-Mesh-Simplification (Sven Forstmann; as bundled in the `fast_simplification` package, github.com/pyvista/fast-simplification) | MIT (notice in the file's header) | the detailed creatures' mesh simplifier, in Java so no player needs Python |
| `src/main/java/com/moddingfromamod/species/mesh/MeshBoxMath.java` | `euler_matrix`, `euler_from_matrix` and `rotation_matrix` ported from `transformations.py` (Christoph Gohlke, The Regents of the University of California; as bundled in trimesh, github.com/mikedh/trimesh) | BSD-3-Clause (notice in the file's header) | the detailed creatures' game steps and rig turn boxes exactly as the prototype did |
| `src/main/java/com/moddingfromamod/species/mesh/MeshKdTree.java` | in part a Java port of scipy's `cKDTree` build and k=1 query (`scipy/spatial/ckdtree/src`, github.com/scipy/scipy v1.18.1) and of LLVM libc++'s `nth_element`/`partition` (github.com/llvm/llvm-project release/17.x) | BSD-3-Clause (scipy; libc++ is Apache-2.0 with the LLVM exception; both texts in `third_party/mesh-kdtree.LICENSE.txt`) | the detailed creatures' parts step picks the nearest skeleton point as scipy does, ties included |
| `third_party/mesh-kdtree.LICENSE.txt` | the licence texts of scipy and of the LLVM Project | BSD-3-Clause (scipy; the LLVM Project's is Apache-2.0 with the LLVM exception) | travels with `MeshKdTree.java` |
| `src/main/java/com/moddingfromamod/species/mesh/MeshVolume.java` | in part a Java port of scipy.ndimage's Euclidean feature transform (`ni_morphology.c`, v1.18.1), scikit-image's 3D skeletonize (`_skeletonize_lee_cy.pyx.in`, v0.26.0) and trimesh's `subdivide_to_size` voxeliser (github.com/mikedh/trimesh) | BSD-3-Clause (scipy, scikit-image; trimesh is MIT; the texts in `third_party/mesh-volume.LICENSE.txt`) | the detailed creatures' parts step voxelises, thins and measures as the prototype did |
| `third_party/mesh-volume.LICENSE.txt` | the licence texts of scipy, scikit-image and trimesh | BSD-3-Clause (scipy, scikit-image; trimesh is MIT) | travels with `MeshVolume.java` |
| `src/main/java/com/moddingfromamod/species/mesh/MeshNd.java` | Java ports of scikit-image 0.26.0's Lee 3D thinning (`_skeletonize_lee_cy.pyx.in`, github.com/scikit-image/scikit-image), scipy 1.18.1's `_VoronoiFT` and `NI_UniformFilter1D` (`ni_morphology.c`, `ni_filters.c`, github.com/scipy/scipy) and numpy 2.5.5's `aquicksort_` (`quicksort.hpp`, github.com/numpy/numpy) | BSD-3-Clause (notice in the file's header) | the detailed creatures' box fit, in Java so no player needs Python |
| `src/main/java/com/moddingfromamod/species/mesh/NumpyRandom.java` | numpy's random generators reproduced draw for draw: the legacy `RandomState` (MT19937) and `default_rng` (PCG64 through `SeedSequence`), github.com/numpy/numpy | BSD-3-Clause (numpy, and the MT19937 notice it carries; PCG64's is MIT; the texts in `third_party/mesh-numpy-random.LICENSE.txt`) | the detailed creatures' triangles step samples what the prototype sampled |
| `src/main/java/com/moddingfromamod/species/mesh/MeshKMeans.java` | scipy's `kmeans2(..., minit="++")` reproduced step for step (`scipy/cluster/vq.py`, github.com/scipy/scipy) | BSD-3-Clause (scipy's text in `third_party/mesh-kdtree.LICENSE.txt`) | the detailed creatures' palette and feature clusters, as the prototype made them |
| `third_party/mesh-numpy-random.LICENSE.txt` | the licence texts of numpy and of the MT19937 and PCG64 generators it carries | BSD-3-Clause (numpy, MT19937; PCG64 is MIT) | travels with `NumpyRandom.java` |
| `src/main/resources/licenses/cbscript.NOTICE.txt` | CBScript's notice, carried in the jar; quotes fdlibm's notice (Sun Microsystems) | PERMISSION cbscript | the notice travels with the compiler |
| `third_party/cbscript.NOTICE.txt` | the same notice; quotes fdlibm's notice (Sun Microsystems) | PERMISSION cbscript | the notice travels with the compiler |
| `src/main/resources/apprentice/english-words.txt` | SCOWL word list (Kevin Atkinson), Debian `wamerican-small` 2020.12.07 | SCOWL | the Apprentice's spelling check; SCOWL's own permissive licence, not a listed one |
| `src/main/resources/apprentice/english-words.NOTICE.txt` | Debian's copyright file for that list, in full | SCOWL | the notice travels with the list |
| `third_party/scowl.LICENSE.txt` | SCOWL's licence and the notices it includes | SCOWL | the notice travels with the list |
