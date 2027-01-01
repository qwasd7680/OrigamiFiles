# Formal Specification of Implicit Invariants — Origami Files

This document catalogs **36 implicit invariants** across ordering/search, path & transfer safety, binary/parser security, concurrency/caching, native C++ DSP/CTC alignment, and UI/theme/navigation. Each entry gives:
- Formal statement
- Exact code scope
- Verdict: **PROVED** or **REFUTED (Counterexample)**
- Proof sketch or minimal concrete counterexample
- Fix applied and regression test coverage

---

## I. Ordering, Sorting & Search

### INV-01: `FileSorter.naturalCompare` & `compareFileNamesNaturally`
- **Formal statement**:
  1. *(Total Order)* For all strings $a, b, c \in \Sigma^*$: irreflexivity $\neg(a \prec a)$, antisymmetry $a \prec b \implies \neg(b \prec a)$, transitivity $a \prec b \land b \prec c \implies a \prec c$, and totality $a \neq b \implies (a \prec b \lor b \prec a)$.
  2. *(Unicode Numeral Equivalence)* For any two digit characters $d_1, d_2$ with `isDigit(d) == true`, numeric runs strip all characters with `Character.digit(d, 10) == 0` and compare digit values via `Character.digit(d, 10)`.
- **Scope**: `app/src/main/java/com/origami/files/data/FileSorter.kt`
- **Verdict**:
  1. Total Order: **PROVED**. Define the canonical token homomorphism $\phi: \Sigma^* \to T^*$ mapping each maximal digit run $r$ to the tuple $(\text{sigLen}(r), \text{sigDigits}(r), \text{padLen}(r))$ in the `'0'` ordering class (distinct from all non-digit lowercase characters) and each non-digit char $c$ to `lowercaseChar(c)`. `naturalCompare(a, b)` computes lexicographic order on $(\phi(a), |a|, a)$. Since $a$ is a raw string tie-breaker, the map is injective; lexicographic order on an injective image into a totally ordered space is a strict total order. `compareFileNamesNaturally` is lexicographic on $(\text{base}, \text{ext}, \text{raw})$, hence also a strict total order.
  2. Unicode Numeral Equivalence: **REFUTED (Counterexample)**: `naturalCompare("9", "\uFF10")` (ASCII `9` vs fullwidth `０`) compared raw char codes (`'0' < '\uFF10'`) and only stripped ASCII `'0'`, so `"9" < "０"` and `"\u0660\u0661"` sorted after `"9"` instead of numerically as `1`.
- **Fix**: Compare digit values using `Character.digit(c, 10)` and strip any digit with numeric value `0`.
- **Regression test**: `InvariantVerificationTest.fileSorter_naturalCompare_totalOrderAndUnicodeDigits`

### INV-02: `FileSorter.sort` Smart Episode Mode
- **Formal statement**: `sort(items, field, ascending, smartNumericSort)` never throws `IllegalArgumentException("Comparison method violates its general contract!")`, terminates in $O(N \log N)$, and preserves the set of directory/category slot indices produced by the global sort.
- **Scope**: `FileSorter.kt` (`sort`)
- **Verdict**: **PROVED**. Global TimSort uses a pair-independent comparator (directories before files, then field comparator, then `compareFileNamesNaturally`), which is a strict total order. The optional smart episode pass extracts the exact index list `positions` belonging to each single category, sorts that sublist by the pair-independent total order `(nullsLast<EpisodeKey>(), compareFileNamesNaturally)`, and writes back strictly into `positions`. Because no pair-dependent comparator is ever passed to `sortWith`, no cycle can exist.
- **Regression test**: `InvariantVerificationTest.fileSorter_sort_smartEpisodePreservesSlotsAndTerminates`

### INV-03: `AppVersionComparator.compare`
- **Formal statement**: Forms a strict weak order on all version strings.
- **Scope**: `AppUpdateRepository.kt` (`AppVersionComparator`)
- **Verdict**: **PROVED**. Each version string maps deterministically to `(coreInts, prereleaseEmptyFlag, prereleaseTokens)` where numeric prerelease tokens sort below alphanumeric tokens and shorter prefixes sort earlier. Lexicographic comparison over this deterministic projection is transitive and antisymmetric.

### INV-04: `ParsedLyrics.activeIndexAt`, ELRC Translation Merge & YRC Word Trimming
- **Formal statement**:
  1. `activeIndexAt(positionMs)` returns the largest index $i$ with `lines[i].timeMs <= positionMs` when `lines` is sorted by non-null `timeMs` (or `-1` if none).
  2. Merging a translation line within `TRANSLATION_MERGE_WINDOW_MS = 20 ms` never discards word-level timing (`words`) from the paired line.
  3. Every `LyricWord` emitted by `parseYrc` has non-empty `text`, and `endTimeMs >= max(word.endMs)`.
- **Scope**: `LyricsParser.kt`
- **Verdict**:
  1. `activeIndexAt`: **PROVED** (standard binary search invariant on sorted non-null timestamps).
  2. Translation merge: **REFUTED (Counterexample)**:
     ```
     [00:04.99]你好世界
     [00:05.00]<00:05.00>Hello <00:05.50>world
     ```
     Because `4990 <= 5000` and `5000 - 4990 = 10 <= 20`, `merged[lastIndex] = prev.copy(translation = entry.text)` silently dropped `entry.words`!
  3. YRC trimming: **REFUTED (Counterexample)**: `[0,1000](0,500,0)   (500,500,0)hi` trims the first word to `""` and leaves an empty `LyricWord("", 0, 500)`.
- **Fix**: When merging two lines within 20 ms and `prev.words.isEmpty() && entry.words.isNotEmpty()`, promote `entry` as primary and attach `prev.text` as `translation`. Filter out words whose trimmed text is empty in `parseYrc` and derive `endTimeMs` after filtering.
- **Regression test**: `InvariantVerificationTest.lyricsParser_preservesWordTimingAndDropsEmptyYrcWords`

---

## II. Path Confinement, Filesystem & Transfer Safety

### INV-05: `MarkdownHtmlRenderer.resolveLocalImageUrl`
- **Formal statement**: No relative image path (including `..`, symlinks, URL-encoded `%2e%2e`, or sibling prefixes `/base2/a.png` vs `/base`) can resolve outside `baseDirectory.canonicalFile`.
- **Scope**: `MarkdownHtmlRenderer.kt` (`resolveLocalImageUrl`)
- **Verdict**: **PROVED**. Both `baseDirectory` and the resolved `candidate` are normalized via `canonicalFile`. The check appends `File.separator` to `basePath` when absent and asserts `candidate.path.startsWith(basePathWithSep)`, ruling out both symlink escapes and prefix collisions.

### INV-06: `SmbPathUtils.normalize` & `SmbPathUtils.childPath`
- **Formal statement**: Neither function permits `".."` path segments, backslashes as unnormalized separators, or traversal outside the parent directory.
- **Scope**: `SmbModels.kt` (`SmbPathUtils`)
- **Verdict**:
  - `normalize`: **PROVED** (replaces `\` with `/`, splits, filters empty/`.`, rejects any `".."` segment via `require`).
  - `childPath`: **REFUTED (Counterexample)**: `SmbPathUtils.childPath("Movies", "../Secrets")` did not pass `name` through `validLeaf` or `normalize`, returning `"Movies/../Secrets"`.
- **Fix**: Validate `childPath` leaf/relative segments via `normalize` (rejecting `".."`).
- **Regression test**: `InvariantVerificationTest.smbPathUtils_childPath_rejectsTraversal`

### INV-07: Local & Root Leaf Confinement + Root `/` Protection
- **Formal statement**: `createFolder`, `createTextFile`, and `rename` only operate on a single leaf entry inside `parentPath`; `RootRepository.deletePaths` and `deletePathsIndividually` never delete `/` or any normalized equivalent (`//`, `/.`, `/data/..`).
- **Scope**: `StorageRepository.kt`, `RootRepository.kt`
- **Verdict**: **REFUTED (Critical Counterexamples)**:
  - `StorageRepository.createFolder(parent, "../../outside")` and `createTextFile(parent, "../evil.txt")` bypassed `validLeaf(name)`.
  - `RootRepository.deletePaths(listOf("//"))`, `listOf("/.")`, `listOf("/data/..")` bypassed the naive `p == "/"` check and could execute `rm -rf '//'` as `uid=0`!
  - `SmbRepository`, `WebDavRepository`, and `FtpSftpRepository` `createFolder`/`createTextFile` also lacked `validLeaf(name)` validation.
- **Fix**: Enforce `validLeaf(name)` in local/root/remote `createFolder`, `createTextFile`, and `rename`. Add `RootRepository.isUnsafeRootPath(p)` normalizing via `java.nio.file.Paths.get(p).normalize()` (collapsing `//`, `.`, `..`) and rejecting empty, non-absolute, or `/` paths.
- **Regression test**: `InvariantVerificationTest.pathConfinement_rejectsTraversalAndUnsafeRootDelete`

### INV-08: `StorageScanPruner` Path Normalization & Rename Integrity
- **Formal statement**:
  1. `normalizePath` is idempotent, preserves `"/"`, collapses repeated slashes, resolves `.`/`..`, and aliases `/sdcard` ≡ `/storage/emulated/0`.
  2. `renameInScan` never produces duplicate entries for `newPath` and keeps `largeFilesCount`/`apkCount`/`tempFilesCount` and byte totals equal to the sums over the lists.
- **Scope**: `StorageScanPruner.kt`
- **Verdict**: **REFUTED (Counterexamples)**:
  - `normalizePath("///")` returned `""` (empty string) instead of `"/"`.
  - `normalizePath("/sdcard//Download")` returned `"/storage/emulated/0//Download"`, failing `matchesDeleted` against `"/storage/emulated/0/Download"`.
  - `deleteIfUnchanged` threw `NoSuchFileException` instead of returning `false` when the file disappeared between scan and delete.
  - `renameInScan` renaming `a.tmp` over an existing cleanable `b.tmp` left duplicate paths if `b.tmp` wasn't filtered out.
- **Fix**: Collapse consecutive slashes, resolve `.`/`..` segments while preserving leading `"/"`, return `false` on `NoSuchFileException` in `deleteIfUnchanged`, and deduplicate normalized paths in `renameInScan`.
- **Regression test**: `InvariantVerificationTest.storageScanPruner_normalizesDoubleSlashAndRoot`

### INV-09. Archive paths, expansion limits and source removal

- Ordinary extraction and preview use `ArchiveReader` and `ArchiveExtraction`. Member names cannot point outside the staged directory. Decoders get a bounded output stream and cannot choose filesystem paths. Files are created exclusively. Name collisions and size or checksum failures abort publication.
- Ordinary extraction counts output using checked 64-bit arithmetic. Before publishing, it enforces the caller's optional budget, available space when reported by the destination, and declared file sizes. Seekable archives also check their declared total before writing. Unknown sizes are charged as data arrives. TAR traversal charges headers and padding against a separate 64 MiB budget, including when skipping members. Previews stay bounded to 512 MiB per file.
- Native RAR sets use one logical decoder stream over validated packed extents. Headers, recovery records and padding stay outside that stream. Continuation flags, member properties and volume order must match. The terminal part carries the checksum of a split file. A byte-split `.rar.001` uses a concatenated channel. RAR volumes are kept on success and are excluded from in-place extraction.
- Archive removal is opt-in. In ordinary extraction the source is checked before and after writing. Each completed archive is published before the final cancellation and identity checks and deletion. A failed removal leaves the saved output in place.
- Ordinary extraction only prompts for passwords when ZIP, 7z or RAR metadata indicates encryption. A failed metadata read alone does not trigger a prompt. Full still uses the native plan for in-place recovery.
- Full's in-place mode uses [HatchZip's native space plan and journal](https://github.com/xevrion/hatchzip/blob/b65cdd0eb7158d1df283706685deeb9839f897e0/docs/how-it-works.md). It can process larger archives after the user reviews the estimated peak space requirement. The app verifies the selected volumes, passes open descriptors to the engine, and removes only empty files whose inode still matches the one reported by the engine. A paused task keeps its output and journal. Lite omits the JNI bridge and library and leaves any existing journals untouched. Both editions support ordinary extraction and explicit deletion after successful extraction.
- Remote archives are read-only. The browser preserves the original server folder and keeps the server URI separate from local extraction paths. SMB ZIP, 7z and RAR readers use bounded, seekable reads. Only the requested entry is published into the preview cache after validation. Sequential archives use a staged local copy. The original connection identity is checked before access. Missing version metadata limits cache reuse to the current browsing session.
- Coverage includes `InvariantVerificationTest`, `ArchiveRoundTripTest`, `RarVolumesTest`, `ArchiveRemovalTest`, `ArchiveDeviceTest`, `ArchiveDialogsTest`, `RemoteArchiveChannelTest` and `RemoteArchivePreviewTest`.

### INV-10: Collision-Free Output Publication
- **Formal statement**: Publishing staged outputs never silently overwrites an unrelated file created concurrently by another process/caller.
- **Scope**: `LocalTransfers.kt` (`StagedOutput`), `ApkSigningAndOptimizeEngine.kt` (`buildOutputFile`, `atomicMove`)
- **Verdict**: **REFUTED (Counterexample)**: `StagedOutput.lock` only synchronizes in-process `StagedOutput` callers, and POSIX `rename(2)` / `Files.move(..., REPLACE_EXISTING)` overwrites targets created concurrently between `availableName()` and `move()`. `buildOutputFile` + `atomicMove` has the same TOCTOU window across concurrent APK tool runs.
- **Fix**: Document POSIX limitation; in `ApkSigningAndOptimizeEngine.atomicMove`, reserve target via `Files.createFile`/non-replacing move retry loop (`availableName`) under a lock so concurrent in-process APK tool runs cannot overwrite each other.

---

## III. Binary Format, Parser & Recursion Safety

### INV-11: `LegacyOleParser` Acyclicity & Offset Overflow
- **Formal statement**: Reading any FAT or MiniFAT chain terminates without repeating any sector, and every computed byte offset fits safely in `Long` without 32-bit `Int` overflow.
- **Scope**: `office/LegacyOleParser.kt`
- **Verdict**:
  - DIFAT chain: **PROVED** (uses `seenDifat: HashSet<Int>` and bounds `difatSectorCount <= physicalSectors`).
  - FAT/MiniFAT chains: **REFUTED (2 Counterexamples)**:
    1. `fat[0] = 0` caused `readChain` to loop `maxSteps = 65,552` times, returning 20 MB of repeated sector 0 garbage.
    2. `val off = sector * miniSectorSize` in `readMiniChain` used 32-bit `Int` math; `sector = 0x04000001` with `miniSectorSize = 64` wrapped to `off = 64` (in-bounds!), reading wrong bytes.
- **Fix**: Track `visited = BooleanArray(table.size)` in both `readChain` and `readMiniChain` (stopping immediately on cycle), and compute `off = sector.toLong() * miniSectorSize.toLong()`.
- **Regression test**: `InvariantVerificationTest.legacyOleParser_stopsOnFatCycleAndPreventsIntOverflow`

### INV-12: `JksKeyStoreReader` Allocation Bounds
- **Formal statement**: No length field read from a JKS file can allocate more bytes than remain in the input stream or pass a negative size to `ByteArray(...)`.
- **Scope**: `apk/ApkKeystoreManager.kt` (`JksKeyStoreReader`)
- **Verdict**: **REFUTED (Counterexample)**: `keyLen = dis.readInt(); ByteArray(keyLen)` and `certLen = dis.readInt(); ByteArray(certLen)` lacked bounds checks; `0x7FFFFFFF` or `-1` threw `OutOfMemoryError` / `NegativeArraySizeException`.
- **Fix**: Validate `len in 0..remaining` before every `ByteArray(len)` and `certCount` against `remaining / 4` using a tracked remaining-byte counter (or `ByteBuffer`).
- **Regression test**: `JksReaderTest.jksReader_rejectsOversizedOrNegativeLengths`

### INV-13: `ApkArchiveInspector.detectSigningBlockSchemes`
- **Formal statement**: All EOCD, CD, Signing Block footer/header, and ID-value pair offsets stay strictly within `[0, fileLen)` and agree in header/footer size.
- **Scope**: `ApkArchiveInspector.kt`
- **Verdict**: **PROVED**. Verifies `searchLen <= 65557`, `cdOffset in 32..fileLen`, `blockSizeInFooter in 24..32MB`, `blockStart >= 0`, `blockSizeInHeader == blockSizeInFooter`, and `pairLen in 4..pairs.remaining()`.

### INV-14: XXE / Entity Expansion Immunity
- **Formal statement**: All XML parsers reject `DOCTYPE` declarations, external entities, and entity expansion attacks.
- **Scope**: `OfficeXmlUtils.kt`, `WebDavRepository.kt`, `NfoMetadataParser.kt`, `TtmlLyrics.kt`
- **Verdict**: **PROVED** (`disallow-doctype-decl`, external general/parameter entities disabled, or pre-rejected `<!DOCTYPE`/`<!ENTITY` + empty `EntityResolver`).

### INV-15: Bounded Recursion Depth in Parsers
- **Formal statement**: Deeply nested untrusted Markdown, JSON, PPTX `<grpSp>`, or DOCX `<tbl>`/`<sdt>` never causes `StackOverflowError`. Also `SimpleJson` `\uXXXX` rejects negative signs.
- **Scope**: `MarkdownHtmlRenderer.kt`, `AppUpdateRepository.kt` (`SimpleJson`), `office/PptxParser.kt`, `office/WordParser.kt`
- **Verdict**: **REFUTED (Counterexamples)**:
  - 5,000 nested `>` / `[*` in `MarkdownHtmlRenderer` → `StackOverflowError`.
  - 5,000 nested `[` in `SimpleJson.parse` → `StackOverflowError`.
  - `"\u-123"` in `SimpleJson.parse` passed `hex.toInt(16)` (accepts leading `-`!).
  - Deeply nested `<grpSp>` / `<tbl>` in PPTX/DOCX → `StackOverflowError`.
- `MarkdownHtmlRenderer`, `SimpleJson`, `PptxParser`, and `WordParser` limit recursion to 64 levels. Markdown lists and blockquotes share a block depth counter. Require all 4 chars of `\uXXXX` to satisfy hex digit range `[0-9a-fA-F]`.
- DOCX pagination uses section geometry and printer’s points. Screen size, zoom and paper color only affect drawing. Embedded pictures are decoded for the current sheet. The preview needs no network, WebView, external application or companion PDF. `WordPaginatorTest` and `WordPaperScreenTest` cover page boundaries, columns, repeated fields, tables, image placement and zoom.
- DOCX resolves paragraph and character styles, theme fonts and script slots before measuring text. `WordTypographyTest` covers language-sensitive spacing, character clusters, compatible line wrapping, tab positions, grid leading and cached page boundaries. Keep a saved page boundary at the start of a paragraph from inserting another page if automatic pagination has already moved the paragraph.
- `app/src/main/resources/word/advances.txt` records measured desktop line heights, average widths and advances in units of 1/4096 em. The first line identifies the Unicode characters. Each later row starts with the family ID, style (bold bit 0, italic bit 1), line height and average width. `pairs.txt` records the corresponding signed pair adjustments for common Latin letters, measured using the Windows text layout API. These resources contain no font outlines. Keep both available to the JVM and Android class loaders, including minified builds.
- `WordTypefacesTest` checks the bundled font variants, fallback shaping, locale and per-document font isolation. Embedded faces are read from local DOCX parts on API 29+ and held in memory for the current book, with a 16 MiB limit per face and 24 MiB total. Only the open fallback fonts are cached across documents. Their sources, hashes and licenses are in `app/src/main/assets/licenses/word-fonts.txt`.
- **Regression tests** include `InvariantVerificationTest.parsers_handleDeepNestingWithoutStackOverflow` for JSON and `MarkdownHtmlRendererTest.nestedListsShareTheBlockDepthLimit` for ordinary lists and task lists.

### INV-16: `ApkXmlEditorEngine.applyBatchReplace` Cancellation
- **Formal statement**: Long batch regex replacement responds promptly to coroutine cancellation.
- **Scope**: `apk/ApkXmlEditorEngine.kt`
- **Verdict**: **REFUTED (Counterexample)**: `applyBatchReplace` lacked `currentCoroutineContext().ensureActive()` inside loops (present in `previewBatchReplace`).
- **Fix**: Check `ensureActive()` inside `applyBatchReplace` entry/line loops.

---

## IV. Concurrency, Caching & State-Machine Invariants

### INV-17: `PipelinedChunkStream` Lifecycle, Short-Read Poisoning & Overflow
- **Formal statement**:
  1. `onClose()` runs at most once and never concurrently with `readAt()`.
  2. No truncated non-EOF chunk is ever stored in `ChunkBlockCache`.
  3. `ChunkBlockCache.lengths` is bounded.
  4. `maxChunkExclusive` never overflows `Long` for `totalLength` near `Long.MAX_VALUE`.
- **Scope**: `PipelinedChunkStream.kt`
- **Verdict**:
  1. Close synchronization: **PROVED** (Dekker-style seq-cst ordering: `activeReads.incrementAndGet()` executes before reading `closed.get()`, while `close()` sets `closed = true` before checking `activeReads.get() == 0`; `closeDispatched.compareAndSet(false, true)` ensures at-most-once execution).
  2. Short-read cache poisoning: **REFUTED (Counterexample)**: `totalLength = 5_000_000`, chunk 1 reads `65536` then `0` → caches `ByteArray(65536)` permanently causing premature EOF on all subsequent seeks past 1.06 MB.
  3. Unbounded `ChunkBlockCache.lengths`: **REFUTED** (`HashMap` never evicted).
  4. `totalLength + chunkSize - 1L` overflow: **REFUTED** when `totalLength > Long.MAX_VALUE - chunkSize`.
- **Fix**: Only put `bytes` into `chunkCache` when `bytes.size == expectedLen` (for non-EOF chunks `chunkSize`, for final chunk `totalLength - chunkStart`). Convert `lengths` to a bounded `LinkedHashMap` (`maxLengths = 64`). Compute `maxChunkExclusive = if (totalLength == 0L) 0L else (totalLength - 1L) / chunkSize + 1L`.
- **Regression test**: `InvariantVerificationTest.pipelinedChunkStream_doesNotCacheTruncatedChunk`

### INV-18: `StreamBlockCapture.PartialBlock.record`
- **Formal statement**: After any sequence of `record(from, to)` calls with $0 \le \text{from}, \text{to} \le \text{size}$, `spans` is strictly sorted, pairwise disjoint, non-adjacent (`spans[i].end < spans[i+1].start`), and `coveredBytes == sum(s.end - s.start)`.
- **Scope**: `PlaybackByteCapture.kt`
- **Verdict**: **PROVED by induction**. Base case: empty list satisfies vacuously with `coveredBytes = 0`. Inductive step: if `from >= to`, no-op. Otherwise strict inequalities `s.end < mergedStart` and `s.start > mergedEnd` select exactly the contiguous slice `[firstOverlap..lastOverlap]` of all spans overlapping or adjacent to `[from, to]`. Replacing that slice with `[min(mergedStart), max(mergedEnd)]` preserves strict non-adjacency with neighbors, and adding `(mergedEnd - mergedStart) - removedBytes` preserves `coveredBytes`.
- **Regression test**: `InvariantVerificationTest.streamBlockCapture_maintainsDisjointSortedSpansAndMeasure`

### INV-19: `RemoteMediaDataSource.open` Range Bounds
- **Formal statement**: Negative `dataSpec.position` throws `IOException`; returned `bytesRemaining` never exceeds `source.sizeBytes - position`.
- **Scope**: `RemoteMediaDataSource.kt`
- **Verdict**: **REFUTED (Counterexamples)**:
  - `position = -1` passed `-1 < prebuffer.size` → `ArrayIndexOutOfBoundsException`.
  - `sizeBytes = 1000`, `position = 500`, `length = 800` returned `800` instead of `500`.
- **Fix**: Reject `position < 0L` with `IOException`; clamp `remaining` to `sizeBytes - position` when `sizeBytes >= 0L`.
- **Regression test**: `InvariantVerificationTest.remoteMediaDataSource_validatesRangeAndClampsLength`

### INV-20: `SmbRepository.readFileBytesInMemory` Integrity
- **Formal statement**: Early `read <= 0` in parallel slice reading never silently caches zero-filled bytes.
- **Scope**: `SmbRepository.kt`
- **Verdict**: **REFUTED (Counterexample)**: Short slice read broke out of the loop leaving trailing zeroes in `result` and caching the corrupted array in `rawBytesCache`.
- **Fix**: Throw `IOException` if `filled < sliceLen`, and close replaced `SMBClient` instances on reconnect.

### INV-21: `AppUpdateDownloadCoordinator` Cancellation Monotonicity
- **Formal statement**: Once `cancelDownload()` cancels generation $g$, no late `onProgress` callback for generation $g$ can revert `_state.value` back to `Downloading`.
- **Scope**: `AppUpdateDownloadService.kt`
- **Verdict**: **REFUTED (Counterexample)**: `onProgress` checked `isCancelled(gen)` and mutated `_state.value` outside `synchronized(lock)`.
- **Fix**: Perform the `isCancelled(gen)` check and `_state.value` transition atomically inside `synchronized(lock)`.

### INV-22: `PreviewCache` Returned File Liveness
- **Formal statement**: A file returned by `PreviewCache.load` cannot be deleted by a concurrent `trim()` before `load` finishes trimming.
- **Scope**: `PreviewCache.kt`
- **Verdict**: **REFUTED (Counterexample)**: `load` released the destination lock before calling `trim(setOfNotNull(result, protect))`.
- `load()` registers the path under the file lock and keeps it active through its own trim. Lock selection, active paths, and explicit protection use the same normalized absolute path. The eviction pass checks active paths under the lock immediately before deletion.
- `PreviewCacheTest.trimRechecksPinsAfterAcquiringTheFileLock` covers an eviction scan that overlaps a cache hit. `unnormalizedPathStillPinsActiveFileDuringTrim` covers a hit through a path alias before the pin is registered.

Manual cache cleanup only removes completed files matching the confirmed inventory, including the file identity, size and last modification time. It rejects symbolic links and unexpected paths, skips staged output, checks pins and locks during preview eviction, and resets thumbnail and artwork indices after removal. `AppCacheCleanerTest` and `SettingsScreenTest` cover races, selection and cancellation.

### INV-23: `AlignmentCache.write` vs `OnDeviceAlignment.clearCache` & `OnlineLyricsMatcher.saveCached`
- **Formal statement**: Cache writes are atomic (`temp` + `ATOMIC_MOVE` + `REPLACE_EXISTING`) and serialized against `clearCache()`.
- **Scope**: `AlignmentCache.kt`, `OnDeviceAlignment.kt`, `OnlineLyricsMatcher.kt`
- **Verdict**: **REFUTED (Counterexamples)**:
  - `clearCache()` ran without acquiring `serial` Mutex, deleting `writing.tmp` mid-write.
  - `AlignmentCache.write` omitted `REPLACE_EXISTING`.
  - `OnlineLyricsMatcher.saveCached` used non-atomic `file.writeText(...)`.
- **Fix**: Acquire `serial` Mutex in `clearCache()`, add `REPLACE_EXISTING` (with fallback non-atomic move), and write `OnlineLyricsMatcher` cache atomically via temp file + rename.

### INV-24: Crash-Safe Atomic Persistence & Bounded Video Metadata Cache
- **Formal statement**: Persistence helpers sync to disk (`fd.sync()`) before atomic rename with safe temp cleanup, and `VideoMetadataCacheStore` is bounded.
- **Scope**: `PlaybackHistoryStore.kt`, `MediaLibraryIndexStore.kt`, `UserPlaylist.kt`, `VideoMetadataCacheStore.kt`
- **Verdict**: **REFUTED (Counterexamples)**: Missing `fd.sync()`, non-atomic `writeText` fallback, and unbounded `.json` accumulation in `VideoMetadataCacheStore`.
- **Fix**: Route all writes through `AtomicPersistence.writeTextAtomic` (with `fd.sync()` + `ATOMIC_MOVE`) and evict oldest entries in `VideoMetadataCacheStore` beyond `MAX_ENTRIES = 500`.

### INV-25: `ThumbnailLoader.RemoteThumbDiskCache` Thread Safety & Eviction
- **Formal statement**: Concurrent `put()` and `pruneIfNeeded()` maintain count $\le$ `maxFiles` without racing to delete newly written files.
- **Scope**: `ThumbnailLoader.kt`
- **Verdict**: **REFUTED (Counterexample)**: Unsynchronized `put`/`pruneIfNeeded` raced and scanned/sorted the full directory on every write.
- **Fix**: Synchronize access and maintain an in-memory LRU count/entry map (pruning only when `count > maxFiles`).

### INV-26: `SmbConnectionConfig.cacheSource` Injectivity
- **Formal statement**: Distinct connection identities (`id`, `protocol`, `host`, `port`, `shareName`, `domain`, `username`, `anonymous`, and `useHttps` for WebDAV) produce distinct `cacheSource` strings.
- **Scope**: `SmbModels.kt`
- **Verdict**: **PROVED**. Each field is encoded as `len:value` (length-prefixed self-delimiting), and field count is uniquely determined by `protocol` (which is itself encoded). Therefore the encoder is injective.
- **Regression test**: `InvariantVerificationTest.smbConnectionConfig_cacheSource_isInjective`

### INV-27: `ConnectionVault` & `SftpTrust` Authenticated Encryption / TOFU
- **Formal statement**: Valid GCM ciphertexts decrypt cleanly; truncated/corrupted ciphertexts fail cleanly with `GeneralSecurityException`/`IllegalArgumentException` rather than `IndexOutOfBoundsException`; `ApkKeystoreManager.readSavedProfiles` recovers cleanly if Android KeyStore invalidates its key.
- **Scope**: `ConnectionVault.kt`, `apk/ApkKeystoreManager.kt`, `SftpTrust.kt`
- **Verdict**:
  - `SftpTrust`: **PROVED** (`StrictHostKeyChecking=yes`, pinned SHA-256 fingerprint verified before auth).
  - `ConnectionVault.decrypt`: **REFUTED (Counterexample)**: Passing `""` or 5-byte Base64 throws `IllegalArgumentException` / `ArrayIndexOutOfBoundsException` from `GCMParameterSpec` / `doFinal(bytes, 12, bytes.size - 12)`.
  - `ApkKeystoreManager.readSavedProfiles`: **REFUTED (Counterexample)**: Uncaught `AEADBadTagException` permanently crashes `listProfiles()` after KeyStore invalidation.
- **Fix**: Validate `bytes.size >= 28` (12-byte IV + 16-byte GCM tag) in `ConnectionVault.decrypt`. Wrap `readSavedProfiles` decryption in graceful recovery (returning built-in debug profile + clearing corrupted keystore entry metadata only if unreadable).
- **Regression test**: `InvariantVerificationTest.connectionVault_rejectsShortCiphertextCleanly`

---

## V. Native C++ DSP, CTC DP, Memory Safety & Lyric Timing

### INV-28: `neri_lyricalign_ctc.cpp` Detour Uniqueness & Frame-0 Hint Cost
- **Formal statement**:
  1. Every state in `StateChain` has at most one incoming detour.
  2. At frame 0, entering state 2 (the first symbol of line 0) applies `entrances[0].hint.cost(firstFrame_)`.
- **Scope**: `app/src/full/cpp/lyricalign/neri_lyricalign_ctc.cpp`
- **Verdict**:
  1. Detour uniqueness: **PROVED** (`chain.size()` increases strictly monotonically; each aside/missing-line detour targets a newly appended blank/symbol/foreignVoice state).
  2. Frame-0 hint cost: **REFUTED (Counterexample)**: `Search::start()` copied `emission_[0..2]` directly without subtracting `entrances[0].hint.cost(firstFrame_)` for state `2`.
- **Fix**: Subtract `entrance.hint.cost(firstFrame_)` for any entrance with `state == 2` in `Search::start()`. Also replace linear `std::find_if` in `detourInto` with an $O(1)$ lookup vector.

### INV-29: `neri_lyricalign_words.cpp` (`spreadOut` & `settleWords`)
- **Formal statement**: Every settled unit satisfies `0 <= starts[i] < frames`, `starts[i] < starts[i+1]`, and `spans[u].first <= spans[u].last <= spans[u+1].first`.
- **Scope**: `app/src/full/cpp/lyricalign/neri_lyricalign_words.cpp`
- **Verdict**: **REFUTED (2 Counterexamples)**:
  1. When `starts.size() > frames`, backward clamping in `spreadOut` drives `starts[0]` negative (colliding with the `-1` unaligned sentinel!).
  2. `settleWords` updated `span.last = max(span.last, span.first)` without clamping `span.last` against `next.first`, allowing overlapping spans (`spans[0] = [105, 120]`, `spans[1] = [115, 130]`).
- **Fix**: Skip settling if `starts.size() > frames` (and assert clamping to `[0, frames - 1]`). After updating `starts`, clamp `spans[prev].last = min(spans[prev].last, spans[curr].first)` when `curr` starts strictly after `prev`.

### INV-30: `neri_lyricalign_mel.cpp` Finite-Sample Hygiene & Block Validity
- **Formal statement**: Non-finite input samples (`NaN`, `±Inf`) never contaminate `energy_`, `rms`, or any emitted mel window; `MelRecorder::frame()` never dereferences a released block.
- **Scope**: `app/src/full/cpp/lyricalign/neri_lyricalign_mel.cpp`
- **Verdict**: **REFUTED (2 Counterexamples)**:
  1. `push()` sanitized `resampled_` *after* `resampler_.push()` (so one `NaN` poisoned `taps_` FIR outputs), and `finish()` never sanitized `resampler_.flush()` at all — a trailing `NaN` made every mel window value `NaN`!
  2. `frame()` returned `blocks_[b].data() + offset` without checking `blocks_[b].empty()`.
- **Fix**: Sanitize input samples into a scratch buffer *before* `resampler_.push()`, sanitize `resampled_` inside `finish()`, and return `nullptr` from `frame()` if `blocks_[b].empty()`.

### INV-31: `SongSession` Listener Bounds, Zero-Frame Clip & JNI Null Safety
- **Formal statement**: `storeScores` rejects negative `listener` and signed integer overflow; `finishAudio` returns `0` when `frames_ == 0`; JNI entry points never pass null `jobject`/`jarray` to `GetDirectBufferAddress`/`GetArrayLength`.
- **Scope**: `neri_lyricalign_session.cpp`, `neri_lyricalign_jni.cpp`
- **Verdict**: **REFUTED (Counterexamples)**:
  - `listener = INT_MIN`, `windows_ = 2`, `stored_ = 0`: `listener * windows_` wraps to `0` (signed overflow UB), passing bounds check and indexing `heard_[INT_MIN]`.
  - 100 samples at 16 kHz → `frames_ = 0`, `windows_ = 1` (wastes full NN inference to store 0 frames).
  - `nativeOpenPronunciation(null)` and `nativeAlign(..., times=null, ...)` lacked null checks; `lineStartMs` length mismatch was unchecked.
- **Fix**: Check `listener >= 0` using `int64_t` multiplication in `storeScores`; return `0` in `finishAudio` if `frames_ == 0`; add null checks and `starts.empty() || starts.size() == lyrics.lines()` in `neri_lyricalign_jni.cpp`.

### INV-32: `PronunciationTable` Overflow, `placeSkippedAsides` Bound & `median`
- **Formal statement**: `startsOf(wordLengths)` cannot overflow; trailing skipped asides never exceed `lineLimit`; `median` never dereferences an empty vector.
- **Scope**: `neri_lyricalign_pron.cpp`, `neri_lyricalign_song.cpp`
- **Verdict**: **REFUTED (Counterexamples)**:
  - Crafted `wordLengths` summing to $2^{32} + 10$ wrapped `uint32_t` in `startsOf`.
  - Trailing skipped aside at `start = lineLimit = 5000 ms` got `endMs = max(min(5300, 5000), 5020) = 5020 > lineLimit`.
  - `median({})` dereferenced `values.end()`.
- **Fix**: Accumulate with `uint64_t` and reject sums exceeding `total`; clamp `start` and `endMs` to `lineLimit` in `placeSkippedAsides`; return `0.0f` for empty `median`.

### INV-33: `RubyLyricsAligner` & `SmoothLyricClock`
- **Formal statement**:
  1. `RubyLyricsAligner.align` partitions `text` cleanly without splitting UTF-16 surrogate pairs, and rejects Chinese/Korean lines with mismatched syllable counts.
  2. `SmoothLyricClock.step(targetMs, deltaMs)` stays monotonic within `SNAP_THRESHOLD_MS` and never produces `NaN`.
- **Scope**: `RubyLyricsAligner.kt`, `KaraokeLyricLine.kt`
- **Verdict**: **REFUTED (Counterexamples)**:
  - `RubyLyricsAligner.align("我爱你", "wo ai")` returned a smashed single segment `"我爱你" -> "woai"` instead of `null`.
  - Emoji / supplementary-plane characters could be split into unpaired UTF-16 surrogates in `tokenizeJapanese` / `alignSyllableScript`.
  - `SmoothLyricClock.step(1000L, Double.NaN)` poisoned `positionMs` to `NaN` permanently.
- **Fix**: Only allow the all-kanji fallback when `hasKana` (Japanese context) or `scriptCount` matches; step by `Character.charCount(codePointAt)` for surrogate pairs; ignore non-finite `deltaMs` in `SmoothLyricClock.step`.
- **Regression test**: `InvariantVerificationTest.rubyAndSmoothClock_handleMismatchSurrogatesAndNaN`

### INV-34: `AudioSampleReader`, `CodecPump` & `RemoteAlignmentAudio`
- **Formal statement**: Extracted packet boundaries stay within `[0, written]` and fit `inputBuffer.remaining()`; large remote spills cannot hang silently if LRU evicts chunks before polling.
- **Scope**: `AudioSampleReader.kt`, `CodecPump.kt`, `RemoteAlignmentAudio.kt`
- **Verdict**: **REFUTED (Counterexamples)**: Unchecked `Boundary` indices and `inputBuffer.remaining()`, plus 250 ms polling missing evicted chunks on fast LAN (>64 MB / 250 ms).
- **Fix**: Validate `start >= 0 && size >= 0 && start + size <= written` in `AudioSampleReader` and `size <= buffer.remaining()` in `CodecPump.feed`. Check `streamCapture.partialSignature()` before copying partial blocks and use adaptive shorter polling (40 ms) while actively spilling.

---

## VI. UI, Theme, Contrast & Navigation (DESIGN.md v3)

### INV-35: WCAG AA Contrast (`AlbumPaletteExtractor`, `ColorSeed`, `AppearanceScreen`)
- **Formal statement**: Foreground icons/text on `accentArgb` (`AlbumPalette`), `primary` (`ColorSeed` vivid/tinted), and preset color swatch checkmarks (`AppearanceScreen`) maximize WCAG contrast ratio and achieve $\ge 4.5:1$ wherever feasible.
- **Scope**: `AlbumPalette.kt`, `ui/theme/ColorSeed.kt`, `ui/screens/AppearanceScreen.kt`
- **Verdict**: **REFUTED (Counterexamples)**:
  - `AlbumPalette.kt` switched `onAccentArgb` from white to dark at `relativeLuminance > 0.36` instead of the WCAG crossover $\sqrt{1.05 \times 0.05} - 0.05 \approx 0.179$, yielding `2.57:1`–`4.0:1` contrast for mid-bright accents!
  - `ColorSeed.kt` used `Color.White` for `targetTone <= 60`, yielding only `3.17:1` on bright seeds (e.g. yellow `#FFCC00` / green `#34C759`).
  - `AppearanceScreen.kt` hardcoded `Color.White` for preset swatch checkmarks (`~1.5:1` on `#FFCC00`).
- **Fix**: Use explicit WCAG contrast comparison `(contrast(white, bg) >= contrast(dark, bg))` in `AlbumPaletteExtractor`, `ColorSeed`, and `AppearanceScreen`.
- **Regression test**: `InvariantVerificationTest.albumPalette_guaranteesWcagContrast`

### INV-36: Bottom Sheet Elevation, Gesture Stale Closures, Navigation Reset & Thread Safety
- **Formal statement**:
  1. All 16 `ModalBottomSheet`s evaluate `currentSurfaceColor(SurfaceLevel.PAGE)` *inside* `ElevatedSurfaceTheme` and apply `AppShapes.SheetTop`.
  2. `VideoSeekbar` and `PlayerMiniPlayerBar` `pointerInput` handlers never capture stale duration/callback closures.
  3. `MainViewModel.navigateTo` resets `showLyricTimingScreen` when leaving `SETTINGS`.
  4. `PreviewController.openRootViaTempCache` guards against stale async completion.
  5. `PlayerLibraryController.indexByFolder` is thread-safe.
- **Scope**: `CommonChrome.kt` (`OrigamiBottomSheet`), `VideoPreviewScreen.kt`, `PlayerScreens.kt`, `MainViewModel.kt`, `PreviewController.kt`, `PlayerLibraryController.kt`, `ImagePreviewScreen.kt`
- **Verdict**: **REFUTED (Counterexamples)** — all 5 verified in audit and fixed across Phases 1 & 4.
