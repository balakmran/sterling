# Changelog

## [0.14.0](https://github.com/balakmran/sterling/compare/v0.13.0...v0.14.0) (2026-12-31)


### ⚠ Can change findings

* No new findings from the tools: their versions are unchanged. With `coverage.newCodeFrom` set, on any profile that runs `stlCov`, it can newly fail, because it now counts new code that it used to miss: in git submodules, in sources that git takes for binary, when the reference is `@{upstream}` on a branch that has no upstream or tracks a local branch, and when `stlFmt` runs in the same build. It can also pass where it failed, because a branch that moves more than 400 files no longer makes their old lines new. Error Prone, NullAway and SpotBugs gate only new code when you set the new `newCodeFrom`; nothing changes until you do. See [the upgrade notes](https://balakmran.github.io/sterling/upgrading/#0130-to-0140).

### Features

* gate Error Prone and NullAway on new code with errorProne.newCodeFrom ([5d028b6](https://github.com/balakmran/sterling/commit/5d028b6cd2f76c13356a6314a572e8d8908dedfb))
* gate SpotBugs on new code with spotbugs.newCodeFrom ([e531f34](https://github.com/balakmran/sterling/commit/e531f34a020ceba6b9a5e0c1440a2083b60a72fe))
* link each finding in findings.json to its rule's page ([99917f2](https://github.com/balakmran/sterling/commit/99917f2b5dbb6818e8fa6034933517d13f22a212))
* reuse SpotBugs worker JVMs across modules ([a60f8cd](https://github.com/balakmran/sterling/commit/a60f8cdfc522e1a7a0b48fd100bdffc9ffa5d051))
* set every newCodeFrom with the sterling.newCodeFrom property ([9d25806](https://github.com/balakmran/sterling/commit/9d25806547731d72cac18a113750b182f446a3cf))
* **skills:** say what makes a test worth having ([ca692be](https://github.com/balakmran/sterling/commit/ca692be4a43f7525a1a3323757a085a59aab9d2d))
* **skills:** work with the new-code gate in adopt, fix-findings and null-mark-packages ([3ae8ec2](https://github.com/balakmran/sterling/commit/3ae8ec27a4fa477915149cea257990c1634927b3))


### Bug Fixes

* compare sources that git takes for binary in the new-code gates ([7a1cf63](https://github.com/balakmran/sterling/commit/7a1cf63d6a2f27b889912522ab4bca3decec62ea))
* count changes inside git submodules as new code ([e1dd726](https://github.com/balakmran/sterling/commit/e1dd726bf60981ac96a600ae8db396273027d065))
* count only edited lines when a branch moves up to 1,000 files ([f557c58](https://github.com/balakmran/sterling/commit/f557c585adf3bc1043131c043884aee44cf74b41))
* fail on a field that nothing initializes when its declaration changed ([4e880b2](https://github.com/balakmran/sterling/commit/4e880b29542fddad0b64a0259aefe76d1a160048))
* follow a source that moves to another source directory ([91da256](https://github.com/balakmran/sterling/commit/91da256be785a786e1c68d181db08e1acb034661))
* judge a NullAway finding by its field's or method's whole declaration ([5975ceb](https://github.com/balakmran/sterling/commit/5975cebf421e8f57ad864c603f8fe7b712588910))
* judge NullAway findings by whole statements, not whole neighbours ([1891e72](https://github.com/balakmran/sterling/commit/1891e72ceee34aa9cb4ab30fa20fdf2b01cf239b))
* let stlFmt run with stlCheck while newCodeFrom is set ([a75067b](https://github.com/balakmran/sterling/commit/a75067b02aabbcb22cd88a1ea9a169d657d7fc94))
* read a nested git repository only when it has the project's sources ([3a0f9e6](https://github.com/balakmran/sterling/commit/3a0f9e6b85495aac2d7db2b4ad1501680789b796))
* read compile findings that quote a Unicode line separator ([a72c523](https://github.com/balakmran/sterling/commit/a72c523d94cd0e4d28cc6e7db9730a2eb5dd912b))
* read each moved file once when finding new code ([4bfb91e](https://github.com/balakmran/sterling/commit/4bfb91ea73327b030f7c62db25faed99801ead5a))
* read only the files git's index can't vouch for when finding new code ([f1643e0](https://github.com/balakmran/sterling/commit/f1643e0cfc09c320615d6d51aa274e3fd6dd548e))
* resolve @{upstream} in newCodeFrom as git does ([da7a2c1](https://github.com/balakmran/sterling/commit/da7a2c12b56ad3cf2ee1deac9cd50f2b4b71a411))
* say what newCodeFrom can't read in partial and nested clones ([27459bc](https://github.com/balakmran/sterling/commit/27459bc49a661df9253da12f517f21242a016d28))
* say why newCodeFrom can't use a tree or a SHA-256 repository ([b88b4e3](https://github.com/balakmran/sterling/commit/b88b4e3107f86176b31e03134254970c6dabb38e))
* **skills:** gate new code before measuring coverage in adopt ([da0bc4e](https://github.com/balakmran/sterling/commit/da0bc4ec01555569f47c9d67edcaefaff1f78486))
* **skills:** name every module and untested file in the fix-cves report ([39623d6](https://github.com/balakmran/sterling/commit/39623d6ce060aef71ad1298f0beffdd04da483ce))

## [0.13.0](https://github.com/balakmran/sterling/compare/v0.12.0...v0.13.0) (2026-12-27)


### ⚠ Can change findings

* **Error Prone 2.54.0 can report new findings.** Among others, `BadShiftAmount`, `SuppressWarningsDeprecated` and `LoopConditionChecker` fail compilation in more cases on `STANDARD` and `STRICT`, and `IfChainToSwitch` and `MixedMutabilityReturnType` in more cases on `STRICT`. Coverage can also move, because generated classes with `$` in their name and generated code in a moved build directory are now left out. See [the upgrade notes](https://balakmran.github.io/sterling/upgrading/#0120-to-0130).

### Features

* add a script that tries Sterling without changing the build ([f096617](https://github.com/balakmran/sterling/commit/f096617100dbfa3bc001b1403eb4013e3891797d))
* **deps:** bump Error Prone from 2.53.0 to 2.54.0 ([f4a0f70](https://github.com/balakmran/sterling/commit/f4a0f706e15fce728f9b763bb77b15ef319330d8))


### Bug Fixes

* leave out generated classes with $ in their name ([0254223](https://github.com/balakmran/sterling/commit/0254223f7d78e06c282e2e640c8a6ca53fb4b613))
* **skills:** disable dependency verification during read-only CVE scan ([#205](https://github.com/balakmran/sterling/issues/205)) ([4203f97](https://github.com/balakmran/sterling/commit/4203f972ebc867580beeecc195ed7e56a2331e5f))
* **skills:** keep dependency verification on during the CVE scan ([dde14c5](https://github.com/balakmran/sterling/commit/dde14c5d91595e3e08035454467a68b1cc64acb5))
* **skills:** require explicit plan confirmation in non-interactive runs ([#206](https://github.com/balakmran/sterling/issues/206)) ([b55343c](https://github.com/balakmran/sterling/commit/b55343c49583bf446988ff732329bdcea34a8765))
* **skills:** take the reformat's SHA and formatter version from git and stlInfo ([#202](https://github.com/balakmran/sterling/issues/202)) ([60a3634](https://github.com/balakmran/sterling/commit/60a36341ed2aafe5d4f05f6eb095a9938bc96f8a))
* skip generated code in a moved build directory ([bc33fa7](https://github.com/balakmran/sterling/commit/bc33fa77ca72579f4f0cdefad1465484f0be0656))

## [0.12.0](https://github.com/balakmran/sterling/compare/v0.11.0...v0.12.0) (2026-12-17)


### ⚠ Can change findings

* No new findings: the tools' versions are unchanged. A SpotBugs finding without a source line now names its class where the path goes, and one without a message repeats its bug pattern, in the console and the findings file. `stlInfo --json` and the findings file now have published JSON Schemas; their content is unchanged. See [the upgrade notes](https://balakmran.github.io/sterling/upgrading/#0110-to-0120).

### Features

* publish JSON Schemas for every machine-read output ([3cfe94f](https://github.com/balakmran/sterling/commit/3cfe94fb555a5c3344b19bd672e2883a5e5e8bdd))


### Bug Fixes

* compute new-code coverage percentages without overflowing ([03882e3](https://github.com/balakmran/sterling/commit/03882e3229d6caef6b78a3fd3e07d31b920af504))
* declare that new-code coverage's path lookup can return null ([53e193d](https://github.com/balakmran/sterling/commit/53e193d770f5bb811c159a8d8720385eeaef52e2))
* keep stlBugsBaselineScan out of the verification group ([85093d1](https://github.com/balakmran/sterling/commit/85093d1dcd841730f6591078a3d92ab011f65f73))
* never delete a compile's diagnostics while a listener writes them ([e38e7ce](https://github.com/balakmran/sterling/commit/e38e7ceddfbda0d33025e78aed4846cadf0f1f41))
* **skills:** count only ASCII digits in a date version ([7546e22](https://github.com/balakmran/sterling/commit/7546e2211911d22e976f875a2948bc731cd9c2f9))
* **skills:** match fix-cves versions in Scan.java, with property tests ([0a84605](https://github.com/balakmran/sterling/commit/0a846058c55b11f45a040eca5e12176a2b9021e0))
* **skills:** print valid JSON from Detect.java whatever Gradle's output holds ([b09e00d](https://github.com/balakmran/sterling/commit/b09e00d073be5d4b1e28facb4d3f6cd5e060d6f0))
* **skills:** refuse Outcomes.java task paths that aren't plain names ([087d6ab](https://github.com/balakmran/sterling/commit/087d6abcf2cce7de9c138f7f9d26270e94705223))
* start every SpotBugs console line with a path and end it with a message ([77b658e](https://github.com/balakmran/sterling/commit/77b658e9dcf468eaa5dedb450f2f7235004e53ba))

## [0.11.0](https://github.com/balakmran/sterling/compare/v0.10.0...v0.11.0) (2026-12-16)


### ⚠ Can change findings

* No new findings: the tools' versions and the Gradle plugin are unchanged; this release changes only the agent plugin. Its skills' scripts now run with `java` (JDK 17 or later on the `PATH`), so the Git Bash steps for Windows in the fixes below no longer apply. See [the upgrade notes](https://balakmran.github.io/sterling/upgrading/#0100-to-0110).

### Features

* **skills:** move a direct dependency to the newest clean patch in fix-cves ([a5448e5](https://github.com/balakmran/sterling/commit/a5448e58ec623f798cd4fc7bb9515dca7d7b78f6))
* **skills:** run the skills' scripts with java, not bash ([da70490](https://github.com/balakmran/sterling/commit/da704901c529f4e6b38a8269ba38353a60c14da0))


### Bug Fixes

* **skills:** fall back to lowestClean when every newer patch is refused ([d543dd9](https://github.com/balakmran/sterling/commit/d543dd92693b52d1da3b7455c60106bd49fff473))
* **skills:** list advisory ids the project names that OSV doesn't have ([74021d4](https://github.com/balakmran/sterling/commit/74021d46381a04a68921dc9308fa33d3edb95055))
* **skills:** name the proxy settings when fix-cves can't download OSV's database ([115155d](https://github.com/balakmran/sterling/commit/115155da6cb2c5d2f10ad8dc072d0e9b4c9ea8a2))
* **skills:** read SECURITY.md and every build file for ids, and cap fix-cves' tries ([8d0b4dc](https://github.com/balakmran/sterling/commit/8d0b4dcb6ab79e21da94b55e9e56d68e63f6c0fa))
* **skills:** run fix-cves with Git's bash on Windows, and update lockfiles per bump ([b5b2693](https://github.com/balakmran/sterling/commit/b5b2693f7cdbd4e20e53089520eccd244f4a753f))
* **skills:** say how fix-cves runs on Windows, and handles pins and lockfiles ([5da1fd4](https://github.com/balakmran/sterling/commit/5da1fd4c7f48ac2f8ebae71869a3b89d5362f0f2))
* **skills:** stop on a wrapper that can't run, and skip build output in Detect ([21de1a5](https://github.com/balakmran/sterling/commit/21de1a5ded81ecb59f0e3dde94cb44f5ff20c861))
* **skills:** suggest only releases the repositories serve in fix-cves ([0718f07](https://github.com/balakmran/sterling/commit/0718f0701a74c39fee64a8667d5c89e91e7b4e2c))
* **skills:** write detect's source paths with forward slashes on Windows ([492337c](https://github.com/balakmran/sterling/commit/492337c2164fe46acc6df17f21d844f819424cef))

## [0.10.0](https://github.com/balakmran/sterling/compare/v0.9.0...v0.10.0) (2026-12-15)


### ⚠ Can change findings

* No new findings from the tools: their versions are unchanged. JaCoCo now instruments only the classes the build compiles. Sterling's coverage numbers don't change, but a custom JaCoCo report that measures a library's classes now shows them as uncovered; set the agent's `includes` to keep them.

The agent plugin adds the `fix-cves` skill. Nothing in a build has to change. See [Upgrading Sterling](docs/upgrading.md#090-to-0100).

### Features

* add the fix-cves skill ([618f271](https://github.com/balakmran/sterling/commit/618f2713a4a2219689ea089cceb771acae770471))
* instrument only the project's own classes for coverage ([05e44c2](https://github.com/balakmran/sterling/commit/05e44c2ccde6b193bb11d9103f2f048ef844518b))
* keep Error Prone and NullAway loaded between compiles ([bdf7ef0](https://github.com/balakmran/sterling/commit/bdf7ef05d214ae6b159830a2130809ae8fc9b1df))
* scan resolved dependencies for known vulnerabilities ([05331a2](https://github.com/balakmran/sterling/commit/05331a226ac4d5dde69cfc9340d48f934bd6ba7a))


### Bug Fixes

* **deps:** bump gradle-wrapper from 9.9.3 to 9.9.4 ([f59b1da](https://github.com/balakmran/sterling/commit/f59b1da0c534a01b69bc6e504890178618b30b51))
* find the files that use a library in all of its jars ([bb05e5d](https://github.com/balakmran/sterling/commit/bb05e5db0abe70cfa7ea279f8dec89956dc652e9))
* give SpotBugs three compiler threads instead of one set per CPU ([42a426b](https://github.com/balakmran/sterling/commit/42a426bc0eae2c5d500209e7eace58fcda12ed32))
* keep Error Prone loaded only in compiler processes ([77f24ac](https://github.com/balakmran/sterling/commit/77f24ac6698e1f84dc28a29456e45303279b4261))
* match versions in the fix-cves scan as Maven does ([bc6d3f5](https://github.com/balakmran/sterling/commit/bc6d3f529267867114f58b407d1edcc99b493c86))
* name the file and the reason when Sterling can't read or write one ([0e9073e](https://github.com/balakmran/sterling/commit/0e9073e25014d2409b07f5973c6c259644a7f7c0))
* read a Gradle nightly's version, and Windows line endings, in detect.sh ([c468a04](https://github.com/balakmran/sterling/commit/c468a046bd02c8ddd18aad7d4407571c7499b75d))
* recover from a bad download of the vulnerability database ([06cf614](https://github.com/balakmran/sterling/commit/06cf61408b61d31a4360e1e5ac720006005b48c6))
* **skills:** count variant advisories in fix-cves' least vulnerable release ([bf9e0f5](https://github.com/balakmran/sterling/commit/bf9e0f544d40440644f6480069eda73143ff25cf))
* **skills:** download OSV's database again when the saved copy can't be read ([614e1d3](https://github.com/balakmran/sterling/commit/614e1d3c0d198dc10a3075b66a8cd4527f66e5dd))
* **skills:** leave newer empty when a line is already on its newest release ([2e3646f](https://github.com/balakmran/sterling/commit/2e3646ff9273d6629e6d77a208efe662c6069fec))
* **skills:** load the convention plugin once in a multi-module build ([4c48808](https://github.com/balakmran/sterling/commit/4c488083f94c3c8b263bc3db60c235c27817ff00))
* **skills:** name where a redirect moved even when a later release is clean ([b991e7f](https://github.com/balakmran/sterling/commit/b991e7f182f53e2eaba7065bd3d15fa9af273094))
* **skills:** order findings of one module by version in cves.json ([b63ebab](https://github.com/balakmran/sterling/commit/b63ebabc34fd073bd82f96e358b4068c28f5dc1a))
* **skills:** read JaCoCo's report with the JDK's own XML parser ([40cb34f](https://github.com/balakmran/sterling/commit/40cb34fcd0730803c8e508e6b188f0d77d7b4bad))
* **skills:** record task outcomes for the main build only ([e03cdb4](https://github.com/balakmran/sterling/commit/e03cdb43641c12a1f86747bd6d11de859819750a))
* use American spelling in SpotBugs task descriptions and messages ([68158a7](https://github.com/balakmran/sterling/commit/68158a79015c35381749aea1cf01d79f14a74a39))
* warn about an ignored SpotBugs filter for each task that ignores it ([0a8733a](https://github.com/balakmran/sterling/commit/0a8733a4658d7e236ceeaf40e04cff9f0f2c70da))
* warn when an exclude filter in SpotBugs' own block is ignored ([a195161](https://github.com/balakmran/sterling/commit/a195161ebeadceaf2f440dc877257f207242fdf9))

## [0.9.0](https://github.com/balakmran/sterling/compare/v0.8.0...v0.9.0) (2026-12-12)


### ⚠ Can change findings

* No new findings from the tools: their versions are unchanged. A build that failed on a `-Werror` passed through a `CommandLineArgumentProvider` now also lists Error Prone's and NullAway's findings, which `-Werror` used to hide.

`stlSec` and `stlSecBaseline` are now `stlBugs` and `stlBugsBaseline`. The old names still work, with a warning, until 1.0. See [Upgrading Sterling](docs/upgrading.md#080-to-090).

### Features

* end each Sterling error with a link to its troubleshooting entry ([9db3eb4](https://github.com/balakmran/sterling/commit/9db3eb431695b100ff436fc5df3b97230502c0cd))
* rename stlSec to stlBugs, and stlSecBaseline to stlBugsBaseline ([4d0d107](https://github.com/balakmran/sterling/commit/4d0d1078724b07da2d613121330c6aeb24c07cc9))


### Bug Fixes

* don't label Sterling's own pins a project override after the build resolves them ([188f568](https://github.com/balakmran/sterling/commit/188f56824a1b8daf6c4388b8e7f76a0bf89083dd))
* format Java sources in the encoding the compile reads them in ([9f82d0a](https://github.com/balakmran/sterling/commit/9f82d0a0cc3a0a87e625490f20ca807eccb6eeb2))
* leave compilerArgs mutable after taking a project's -Werror out ([8ba0b7c](https://github.com/balakmran/sterling/commit/8ba0b7c84d4c8d275f2a131492ed4cd2320ada81))
* leave the project's Spotless Java format alone when formatting is off ([85d6d1f](https://github.com/balakmran/sterling/commit/85d6d1f5357358b44b53548f81eb0261cfde2984))
* let stlFix patch when the project passes its own -Werror ([c10a591](https://github.com/balakmran/sterling/commit/c10a591b6a2d017a76497c8319a5dd7760ce53b9))
* name the project in stlSecBaseline's hint for a project without classes ([859e1c9](https://github.com/balakmran/sterling/commit/859e1c9235c9b2646a51fc46f815f115436a60ee))
* read a package-info or module-info that isn't UTF-8 in stlInfo ([c0885bb](https://github.com/balakmran/sterling/commit/c0885bb3edcb08d48f1aae4fabd846dc9c79cab9))
* read a SpotBugs exclude filter in the encoding it declares ([c4d2f87](https://github.com/balakmran/sterling/commit/c4d2f871be5832d5f4fbbd609b169b5c28858cff))
* report everything before failing on a -Werror from an argument provider ([a352b5f](https://github.com/balakmran/sterling/commit/a352b5f4127abe83f3d975f73caed37391474b7e))
* **skills:** describe the agent plugin the way Sterling's docs do ([84645f6](https://github.com/balakmran/sterling/commit/84645f6e6fe3234cf53d01a7407ca46fff78b906))
* **skills:** name Sterling the code-quality gate for Java in Codex's summary ([d753c2d](https://github.com/balakmran/sterling/commit/d753c2df3eb49316f9bb32e54986ad573ac6f451))
* warn about a second Java formatter in the project's Spotless block ([77f9eaa](https://github.com/balakmran/sterling/commit/77f9eaa412d55c594a8199d42608d849e48d53ba))

## [0.8.0](https://github.com/balakmran/sterling/compare/v0.7.0...v0.8.0) (2026-12-09)


### ⚠ Can change findings

* No new findings from the tools: their versions are unchanged, and no build that passed fails now. A build that failed on a javac warning under `warningsAsErrors` (`STRICT`) or its own `-Werror` now also lists Error Prone's and NullAway's findings, which javac's `-Werror` used to hide.

See [Upgrading Sterling](docs/upgrading.md#070-to-080).

### Bug Fixes

* count only state a compile wrote, and leave AOT out of notCompiled ([bc17ef9](https://github.com/balakmran/sterling/commit/bc17ef97578ce76f9b1d834a9e6be5d2342403ad))
* flag a toolchain below 21 in stlInfo ([bf45c34](https://github.com/balakmran/sterling/commit/bf45c3408b3b64d7721751bad71187aabb563522))
* keep a finding fresh when the settings can't change its severity ([a78b38d](https://github.com/balakmran/sterling/commit/a78b38d4130477df5c57544182e84fce49580181))
* keep helper tasks out of the sterling group ([73355fd](https://github.com/balakmran/sterling/commit/73355fdacd3433fb1129cadb75e7c5b0941eab08))
* leave immutable compiler arguments alone and put -Werror back ([d6b6f16](https://github.com/balakmran/sterling/commit/d6b6f160c07ef94fee1bb45bfe9752ea3a78fc89))
* mark stale findings and drop duplicates in findings.json ([83a80d6](https://github.com/balakmran/sterling/commit/83a80d6cd8b16425241b0b71bde57865c0ba4e60))
* name compiles that never ran in findings.json ([6ca248b](https://github.com/balakmran/sterling/commit/6ca248b8cf7e2538542cc197a1a8033dbfe04f58))
* point format failures to stlFmt ([afb5272](https://github.com/balakmran/sterling/commit/afb5272e7dffea8485fd263c1dac181c14b83db9))
* report Error Prone findings before failing on javac warnings ([3b4cf29](https://github.com/balakmran/sterling/commit/3b4cf29f032a720dee6b03363d7272ca7b1b801c))
* report everything before failing on a build's own -Werror ([4f9f3c9](https://github.com/balakmran/sterling/commit/4f9f3c9bd4008a65a950d1c42c4a58f0cd72695c))
* show an inactive instructionFloor in stlInfo ([a7f19f9](https://github.com/balakmran/sterling/commit/a7f19f99bdd70b69d1abdab1cbdb7d510637395e))
* **skills:** ignore an unused catalog entry in detect.sh ([225fbfe](https://github.com/balakmran/sterling/commit/225fbfed9861e10de2983e6f5d97888cbbce8ffc))
* use the JDK's XML factories, not the build classpath's ([5ac91dc](https://github.com/balakmran/sterling/commit/5ac91dc1fe047805ca89d752fdf0beb2dc8e0110))
* write no SpotBugs baseline for a module without classes ([1f4470b](https://github.com/balakmran/sterling/commit/1f4470b501b3f49714c87517cde605b72e101bdf))

## [0.7.0](https://github.com/balakmran/sterling/compare/v0.6.0...v0.7.0) (2026-12-07)


### ⚠ BREAKING CHANGES

* **skills:** fix-findings and null-mark-packages need Sterling 0.7.0 or later, and point to the upgrade skill on an older one.

### ⚠ Can change findings

* No new findings: the tool versions are unchanged. `stlFmt` and `stlFmtCheck` no longer run generators that write into a source set, so files a generator would have written before the check no longer count.

See [Upgrading Sterling](docs/upgrading.md#060-to-070).

### Features

* add SpotBugs and coverage findings to the findings file ([f2cfdda](https://github.com/balakmran/sterling/commit/f2cfddabb62d3b0a1233ad53409eccc7f7086847))
* add stlSecBaseline to write the SpotBugs baseline ([#122](https://github.com/balakmran/sterling/issues/122)) ([99e8099](https://github.com/balakmran/sterling/commit/99e8099dfc82a1559db64bdb18e80cf6c8203a93))
* **skills:** read the findings file instead of Gradle's log ([#123](https://github.com/balakmran/sterling/issues/123)) ([92b0130](https://github.com/balakmran/sterling/commit/92b0130c3e79ec61a8b5c21b26b1f32af25f8392))
* write compile findings to build/sterling/findings.json ([e53e32c](https://github.com/balakmran/sterling/commit/e53e32c12c8e2e1b1ecead610b99857ec9b228a2))


### Bug Fixes

* don't run generators to format or check formatting ([3f25fc0](https://github.com/balakmran/sterling/commit/3f25fc020555231b6449c9d306e06e28802b47eb))
* leave generated directories out of Spotless's target ([2ca839a](https://github.com/balakmran/sterling/commit/2ca839a40f5ced099c43edd84fcfcb2a7fbc129b))
* name the project in stlInfo's text ([d47e8da](https://github.com/balakmran/sterling/commit/d47e8da0199890ba00861d86939648385f4cd5ac))
* replace stale compile findings when a failed compile was a full one ([03e40c9](https://github.com/balakmran/sterling/commit/03e40c9c3833f9bc4b10ee5a660e6bcaf58bf577))
* turn off the @Inject checks Gradle plugins can't pass ([10a57c8](https://github.com/balakmran/sterling/commit/10a57c8145305280f3ce7d593b50dde80ab07fba))

## [0.6.0](https://github.com/balakmran/sterling/compare/v0.5.0...v0.6.0) (2026-12-05)


### ⚠ BREAKING CHANGES

* **skills:** the agent skills are now adopt, fix-findings, upgrade and conventions. Invoke them by these names, for example /sterling:adopt in place of /sterling:adopt-sterling.
* errorProne.disabledChecks is replaced by errorProne.checks, a map from check name to severity. disable(...) works as before, and stlInfo --json keeps its disabledChecks key.
* format.ratchetFrom no longer sets coverage.newCodeFrom. To keep measuring new code only, set newCodeFrom to the same reference.
* stlCheck now fails for a module with code and no tests, including one tested only from another module, unless its thresholds are 0 or coverage is off. It also runs the tests, and fails with them, when coverage is off.

### Features

* count tests from another module in coverage ([45104be](https://github.com/balakmran/sterling/commit/45104be86812e24e23af9a32aa5204b1818a7aa7))
* coverage.instructionFloor ([#103](https://github.com/balakmran/sterling/issues/103)) ([4386cb8](https://github.com/balakmran/sterling/commit/4386cb8505870ff22390486567db1a8430fa52dc))
* errorProne error and warn ([#101](https://github.com/balakmran/sterling/issues/101)) ([981cb55](https://github.com/balakmran/sterling/commit/981cb5557675a6a2ed3edfb307876ddd96b753ec))
* **skills:** shorter skill names ([bb0a0a6](https://github.com/balakmran/sterling/commit/bb0a0a6b01fd70682cf60eb1230471d5026a56f6))
* stop newCodeFrom defaulting to ratchetFrom ([b63fe7a](https://github.com/balakmran/sterling/commit/b63fe7aa30d446024ee29ed4b8f5c759716e5242))
* treat build/generate* as generated code ([feee731](https://github.com/balakmran/sterling/commit/feee731caa1ba55e8ddc4a331a6f8b583b29ea94))


### Bug Fixes

* fail the gate when code has no tests, and always run the tests ([#93](https://github.com/balakmran/sterling/issues/93)) ([eb454b9](https://github.com/balakmran/sterling/commit/eb454b9096f41a2cec907c722ce9b840200435f7))
* run SpotBugs headless ([#102](https://github.com/balakmran/sterling/issues/102)) ([3749b83](https://github.com/balakmran/sterling/commit/3749b83dbc95a3d824ee50f7f5a0f98bdb6f28cf))

## [0.5.0](https://github.com/balakmran/sterling/compare/v0.4.1...v0.5.0) (2026-12-03)


### ⚠ Can change findings

* No new findings. Error Prone's `StringConcatToTextBlock` is off, because it crashes on Lombok's `@NonNull`. A project that overrides Error Prone with a version older than 2.37.0 fails to compile until it sets `options.errorprone.ignoreUnknownCheckNames = true`.

See [Upgrading Sterling](docs/upgrading.md#040-to-050).

### Features

* nullAway.requireExplicitNullMarking and unmarked package details in stlInfo ([7fe8ef8](https://github.com/balakmran/sterling/commit/7fe8ef84dbef1f89c9c416c37705da5db962e3a7))
* **skills:** add null-mark-packages skill ([eeacda5](https://github.com/balakmran/sterling/commit/eeacda521cfedea1fbd4c2fa36cd84c4e4f0f02b))


### Bug Fixes

* honour errorProne.enabled in source sets added after Sterling ([58e1c6e](https://github.com/balakmran/sterling/commit/58e1c6e60d030ec66621e1fa816bc29fe896eac8))
* skip Spring AOT source sets in stlLint and stlFix ([c975298](https://github.com/balakmran/sterling/commit/c9752983b337a5bc85c558107ca8396de9ae2eb4))
* turn off the Error Prone check that crashes on Lombok's @NonNull ([eee4757](https://github.com/balakmran/sterling/commit/eee47571fca1496fa1e2fd24a8afbf22894a7191))

## [0.4.1](https://github.com/balakmran/sterling/compare/v0.4.0...v0.4.1) (2026-11-30)


### Bug Fixes

* adopt-sterling measures new-code coverage at STANDARD ([4635f7d](https://github.com/balakmran/sterling/commit/4635f7d09a3957e2e9c4a36df715cf528b638073))
* coverage summaries in the Problems report name their project ([911b582](https://github.com/balakmran/sterling/commit/911b582cf7f976b9e4130e6c2575725f021c9aca))
* fix-sterling-findings works only from newLine findings for new code ([e2950f6](https://github.com/balakmran/sterling/commit/e2950f6992327cb313484088060579346a3b7c04))
* new-code coverage diffs only Java files ([4e0bc1c](https://github.com/balakmran/sterling/commit/4e0bc1c1b0a1e27987fbd65a22f1b719889f16db))
* resolve symbolic links before printing new-code coverage paths ([cf49923](https://github.com/balakmran/sterling/commit/cf499237e43752b38ffccfc5f600a58dded37085))
* stlCovNewCode passes without a report when both thresholds are 0 ([1301467](https://github.com/balakmran/sterling/commit/13014672a48ef5a608e4393f7bcc3b5f20375210))

## [0.4.0](https://github.com/balakmran/sterling/compare/v0.3.1...v0.4.0) (2026-11-29)


### ⚠ Can change findings

* `format.ratchetFrom` now also sets the coverage base: a project that sets it gets new-code coverage, so `stlCov` holds only the lines changed since the merge base with that reference to `coverage.instruction` and `coverage.branch`, and names each uncovered line. It fails where it passed when the reference is missing or a shallow clone doesn't reach the merge base (in GitHub Actions, check out with `fetch-depth: 0`). To keep whole-project coverage, set `coverage { newCodeFrom.convention(null) }`; `newCodeFrom = null` falls back to `format.ratchetFrom`.
* `stlLint` compiles every source set, not only `main` and `test`, so Error Prone and NullAway findings in an `integrationTest` suite or test fixtures now fail `stlLint`. `build` already compiled them with the same checks.

See [Upgrading Sterling](docs/upgrading.md#030-to-040).

### Features

* find the lines changed since a git ref ([547157e](https://github.com/balakmran/sterling/commit/547157ebe4fff27d40a307d67b53fa8cbb42cee1))
* measure coverage of new code only, from coverage.newCodeFrom ([79c5a61](https://github.com/balakmran/sterling/commit/79c5a61427a9281c0953702121a65c1fe687da31))
* **skills:** new-code coverage in the adopt, fix, upgrade and conventions skills ([a055d41](https://github.com/balakmran/sterling/commit/a055d41954a6dbfbcc1515f236e5007c6c3c9348))
* tell users newCodeFrom.convention(null) turns new-code coverage off ([47e6668](https://github.com/balakmran/sterling/commit/47e666883f013abdf1b545eecd3eff9a931a6199))
* warn when Sterling is applied to a Kotlin or Android module ([0a2e02a](https://github.com/balakmran/sterling/commit/0a2e02af922bf24364a680c1cd8e1ed528c41ed3))


### Bug Fixes

* new-code coverage follows uncommitted renames and ignores line-ending changes ([cf8e361](https://github.com/balakmran/sterling/commit/cf8e36188467776903b5ed83ff4ac63cec47fc24))
* report a malformed reference by name, and test the missing-report failure ([1255aef](https://github.com/balakmran/sterling/commit/1255aef7c7c03b641a6ddcda22bd085ee4375c23))
* stlLint compiles every source set ([7f4d0a2](https://github.com/balakmran/sterling/commit/7f4d0a20254ce866bd846679d46f523122952f30))
* work with Isolated Projects in a multi-module build ([daddc13](https://github.com/balakmran/sterling/commit/daddc13c2e83699e290931847b3da17e6ef15da8))

## [0.3.1](https://github.com/balakmran/sterling/compare/v0.3.0...v0.3.1) (2026-11-28)


### Bug Fixes

* allow warningsAsErrors on LENIENT while Error Prone is off ([b272058](https://github.com/balakmran/sterling/commit/b2720588d24c0663a3d8ed06e3cf08fa0d551ddf))
* count a modular project's @NullMarked packages correctly in stlInfo ([9c2cb0d](https://github.com/balakmran/sterling/commit/9c2cb0d6800c9c8324ec7dfa5ce87df8b115bcab))
* **deps:** bump com.autonomousapps.dependency-analysis ([51d9123](https://github.com/balakmran/sterling/commit/51d9123b45252045db1407a877fbd75c433411b8))
* **deps:** bump gradle-wrapper from 9.9.2 to 9.9.3 ([3016ac6](https://github.com/balakmran/sterling/commit/3016ac67cfd4acb7b908b3cc7496a3872966fe58))
* leave a source directory named exactly build/generated out of stlInfo's count ([919875b](https://github.com/balakmran/sterling/commit/919875bd7322e0f62b9b96304b2b0fffa9822481))
* name the files with missed branches when branch coverage is short ([a142ddf](https://github.com/balakmran/sterling/commit/a142ddff92d18fe216d5cc6dda5f9a04868f9221))
* point Problems entries at sources outside the root project ([5fe1d30](https://github.com/balakmran/sterling/commit/5fe1d306ab035cf9c8c432eb8ecd91d06b4ef565))
* **skills:** baseline SpotBugs findings through stlSec in adopt-sterling ([bd5d265](https://github.com/balakmran/sterling/commit/bd5d265fd207d428e2b1498de099e02ad1ca43a1))
* **skills:** look for the java plugin only in detect.sh's plugin list ([f4266a7](https://github.com/balakmran/sterling/commit/f4266a70e6430683c4b36679bc6b01c32937cc12))
* **skills:** say that LENIENT reports Error Prone's errors as warnings ([d80fa12](https://github.com/balakmran/sterling/commit/d80fa12bd19203773532c70c02d59053adcdd2db))

## [0.3.0](https://github.com/balakmran/sterling/compare/v0.2.0...v0.3.0) (2026-11-27)


### ⚠ Can change findings

* Error Prone 2.53.0 adds checks: `EqualsHashCode` flags a class that overrides `hashCode` without `equals`, `ImpossibleNullComparison` covers `Objects.equals`, `Objects.isNull` and `Objects.nonNull`, and `MustBeClosedChecker` enforces `@MustBeClosed` on method and constructor references.
* NullAway 0.14.4 can report new errors in code that passed before: unboxing a nullable `Iterable`'s elements in an enhanced `for` loop, lambda returns checked against unannotated interface methods, and the implicit receiver of a call inside an anonymous class.
* `stlFmtCheck` fails until you run `stlFmt` once: `format.formatAnnotations` is now off, so Sterling formats as google-java-format does and no longer joins annotations onto one line. Commit the result alone and add it to `.git-blame-ignore-revs`, or set `format.formatAnnotations = true` to keep the old layout.
* Console lines changed (`consoleFormat` 1): coverage lines name the source file (`src/main/java/com/example/Foo.java`), and SpotBugs lines are relative to the root project. A script that parses them needs the new shape.

See [Upgrading Sterling](docs/upgrading.md#020-to-030).

### Features

* **Brownfield adoption** ([#45](https://github.com/balakmran/sterling/issues/45)) ([9ca1d48](https://github.com/balakmran/sterling/commit/9ca1d48fef1e339dada00c61ad2571cb3058f219)):
  * `LENIENT` no longer fails compilation on Error Prone or NullAway errors: they print as warnings (`errorProne.errorsAsWarnings`, on by default in `LENIENT`) and javac prints up to 10,000 of them instead of 100. Setting it together with `warningsAsErrors` fails the build.
  * `format.formatAnnotations` (default off) controls whether Spotless joins annotations onto one line. A project's own `formatAnnotations()` step no longer clashes with Sterling's while it is off.
  * JSpecify's annotations are on the compile classpath of every source set, not only `main` and `test`.
  * `spotbugs.baselineFile` takes a baseline, so only new SpotBugs findings fail the build. Findings match by instance hash, not line number, so renaming a class or method brings its findings back.
* **`stlFix`** ([#48](https://github.com/balakmran/sterling/issues/48)) ([734514b](https://github.com/balakmran/sterling/commit/734514bdcf98bfbfc39225113a46275fe5e1a806)): applies Error Prone's suggested fixes, then formats. `errorProne.patchChecks` chooses the checks; the default is `AnnotationPosition`, `EmptyBlockTag`, `MissingOverride`, `OperatorPrecedence`, `PatternMatchingInstanceof` and `UnnecessaryParentheses`. It never runs in the same build as a verification task, is never up to date or cached, and patches even under `-Werror`.
* **Reporting** ([#49](https://github.com/balakmran/sterling/issues/49)) ([7940a51](https://github.com/balakmran/sterling/commit/7940a51c3f7e50219664f904a1c1a96fa04e85cd)):
  * Console format 1: `<path>[:<line>] [<Tool>:<Rule>] <message>`, relative to the root project. `stlInfo --json` reports `consoleFormat`.
  * SpotBugs findings and coverage shortfalls also appear in Gradle's problems report (Gradle 9.x's incubating Problems API). Builds on a Gradle without it are unaffected.
  * A GitHub Actions problem matcher turns the console lines into pull request annotations; see `docs/ci.md`.
  * `stlInfo` shows how many main packages are `@NullMarked`.
* **Tool versions** ([#50](https://github.com/balakmran/sterling/issues/50)) ([f748311](https://github.com/balakmran/sterling/commit/f748311317bd01dba8aed5503d66da9c4ba90c8f)): Error Prone 2.52.0 to 2.53.0 and NullAway 0.14.3 to 0.14.4. In Sterling's own build: Spotless 8.12.0, the SpotBugs Gradle plugin 6.5.15 and Gradle 9.9.2. google-java-format, JSpecify, SpotBugs and JaCoCo are unchanged.

### Bug Fixes

* **skills:** `outcomes.sh` now accepts `stlFix`, so the agent plugin's skills can run it, and the evals' fixtures and checks exercise it ([#52](https://github.com/balakmran/sterling/issues/52)) ([0dbbc4b](https://github.com/balakmran/sterling/commit/0dbbc4b9f3fbd69e9a8192888100811c25470c04)).

### Documentation

* New pages: Sterling in CI, Sterling in plain Gradle, Compatibility and IDE setup, plus a security policy ([#51](https://github.com/balakmran/sterling/issues/51)). The upgrade guide has a 0.2.0 to 0.3.0 section, and the agent plugin's skills cover `stlFix`, baselines and the reformat decision.

## [0.2.0](https://github.com/balakmran/sterling/compare/v0.1.0...v0.2.0) (2026-11-15)


### ⚠ Can change findings

* NullAway now checks `@Contract` bodies (`CheckContracts`) and treats AssertJ and JUnit assertions as null checks (`HandleTestAssertionLibraries`), so compilation can report new NullAway errors.
* Coverage now counts every `Test` task and leaves out generated classes and, with Spring Boot, the main class, so measured coverage changes. See [Upgrading Sterling](docs/upgrading.md#010-to-020).

### Features

* add format and version sources to stlInfo --json ([de4ee48](https://github.com/balakmran/sterling/commit/de4ee48b7eb9cc62cbf453fba4bfa95cc92ff5ec))
* add stlInfo --json ([3be9b5a](https://github.com/balakmran/sterling/commit/3be9b5a3ae4933b64f5fa669d99671c92dec5e0a))
* agent plugin skills and evals ([#34](https://github.com/balakmran/sterling/issues/34)) ([b300ae5](https://github.com/balakmran/sterling/commit/b300ae541e029d18fc322ae197efae9941be9f85))
* check NullAway contracts and test assertions ([26a9163](https://github.com/balakmran/sterling/commit/26a9163c42e767a5bdb77a863bfaf49ae97e4546))
* coverage counts every test task, skips generated and Boot main classes, and failures print ([#30](https://github.com/balakmran/sterling/issues/30)) ([c9e2126](https://github.com/balakmran/sterling/commit/c9e21261a87decee1b8d697152cfa7a8ed530e61))
* format.ratchetFrom ([faf3334](https://github.com/balakmran/sterling/commit/faf3334ff45106370162d3b4c13479ff9fbdfccc))
* format.style ([b8b815b](https://github.com/balakmran/sterling/commit/b8b815b7e2f27b1509794cdeb48f4be39bea5440))
* show tool version overrides ([806b560](https://github.com/balakmran/sterling/commit/806b560c490cfee0fbc5ee7c48b27f6a35f1b3dd))
* **skills:** detection, task outcome and coverage scripts ([f2aa0f9](https://github.com/balakmran/sterling/commit/f2aa0f9170fde07170d0f9488402a2c7c5c5f695))

## [0.1.0](https://github.com/balakmran/sterling/compare/v0.1.0-alpha.6...v0.1.0) (2026-11-14)


### Bug Fixes

* list spotbugsMain with the verification tasks, not in the sterling group ([07e9e13](https://github.com/balakmran/sterling/commit/07e9e13ab7a3158eb2c7879d41d8e8f1077dfa45))
* show the Spotless and JaCoCo versions in stlInfo ([c1bcc13](https://github.com/balakmran/sterling/commit/c1bcc13c7c73bc9296ad604b1ec8fd8bd7c9de76))

## [0.1.0-alpha.6](https://github.com/balakmran/sterling/compare/v0.1.0-alpha.5...v0.1.0-alpha.6) (2026-11-13)


### Features

* fail with a named fix when a project also sets up SpotBugs or Sterling's Spotless steps ([9d69591](https://github.com/balakmran/sterling/commit/9d69591c038ecd4d3a656f1a9799a91ac027b44b))

## [0.1.0-alpha.5](https://github.com/balakmran/sterling/compare/v0.1.0-alpha.4...v0.1.0-alpha.5) (2026-11-13)


### Features

* add SpotBugs effort and report level, with profile defaults ([e698c89](https://github.com/balakmran/sterling/commit/e698c89a2814daeeddea5a08908bef66211ed015))
* turn on NullAway's JSpecify mode only in STRICT ([4fb71f7](https://github.com/balakmran/sterling/commit/4fb71f7168089b2dcef4af9778c947cfedc587fe))

## [0.1.0-alpha.4](https://github.com/balakmran/sterling/compare/v0.1.0-alpha.3...v0.1.0-alpha.4) (2026-11-12)


### Features

* ship one plugin ID, dev.balakmran.sterling ([182021e](https://github.com/balakmran/sterling/commit/182021ee0504a2c3aa9e1141ef7cb4c59afc6675))

## [0.1.0-alpha.3](https://github.com/balakmran/sterling/compare/v0.1.0-alpha.2...v0.1.0-alpha.3) (2026-11-11)


### Bug Fixes

* apply coverage settings after build scripts run, and allow disabling NullAway while it's off ([29f4644](https://github.com/balakmran/sterling/commit/29f4644b560a1ab19d79dedd6f2b5f8c293b6983))

## [0.1.0-alpha.2](https://github.com/balakmran/sterling/compare/v0.1.0-alpha.1...v0.1.0-alpha.2) (2026-11-10)


### Bug Fixes

* declare configuration-cache support to the Plugin Portal ([ca1860c](https://github.com/balakmran/sterling/commit/ca1860c8e77ea53026eb4a2f23aa4ef9671bb068))

## 0.1.0-alpha.1 (2026-11-10)


### Features

* add the base plugin with the sterling extension and stl tasks ([9725f6f](https://github.com/balakmran/sterling/commit/9725f6f20d6fa13ba02675c720e73f70809fc28e))
* add the Java plugin with the JDK 21 daemon and toolchain checks ([18458b2](https://github.com/balakmran/sterling/commit/18458b28c494ab2984ad99b9778362458d6e87cd))
* analyse bytecode with SpotBugs behind spotbugs.enabled ([b0845ce](https://github.com/balakmran/sterling/commit/b0845ce7398fac52e35175bc9cf25030d5739353))
* check @NullMarked code with NullAway behind nullAway.enabled ([ed24745](https://github.com/balakmran/sterling/commit/ed24745f5cc70e000edfcd84dbdb37d57fdb1712))
* format Java sources with google-java-format via Spotless ([acf3f85](https://github.com/balakmran/sterling/commit/acf3f8536ab7015f2e3dfdd3f0666ad2477ba92f))
* run Error Prone in compilation behind errorProne.enabled ([76f0423](https://github.com/balakmran/sterling/commit/76f0423ee9e9d523eb9a61cafcd53cb44573814d))
* test across Gradle 9.0–9.9 and Java 21–25, and skip generated classes in SpotBugs ([1d048e3](https://github.com/balakmran/sterling/commit/1d048e37864504355fa22e45f89847fbfba19357))
* verify test coverage with JaCoCo behind coverage.enabled ([4c0601a](https://github.com/balakmran/sterling/commit/4c0601a0e051f724fb64c27a023fc6f2db9f2661))
* wire check to stlCheck through attachToCheck ([4c8e17a](https://github.com/balakmran/sterling/commit/4c8e17ac4554fcfe4d56cb83341c3b517069680a))
