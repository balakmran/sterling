# Sterling documentation site — Zensical on GitHub Pages

**Status: done, landed 2026-11-30 via #77 and the pull request that linked the
README, the Plugin Portal and the agent plugin to the site.** One of the pull requests listed under v1.0.0 in
[`ROADMAP.md`](../../ROADMAP.md) ("the documentation site (Zensical on GitHub
Pages)"), first planned in [v0.1.0](v0.1.0.md) and moved before 1.0 on
2026-11-29. It changes no behaviour, so it needs no release of its own; this
plan is the spec.

## Goal

Publish the user guide as a searchable site at
`https://balakmran.github.io/sterling/`, built with Zensical, deployed from
CI when a release is published. The site shows the docs for the version on
the Plugin Portal, not for `main`.

The guide moves from `docs/guide/` up to `docs/`, Zensical's default layout;
the plans stay in `docs/plans/` and are never published. The Markdown stays
the source of truth and stays readable on GitHub and as raw text: the
`upgrade-sterling` skill fetches `upgrading.md` raw from a release tag, the
other skills cite guide pages by repository path, and the changelog links
into them. The site is a better way to read the same files, not a second
copy.

Done when the site is live, matches the latest release, fails its CI build
on a broken link or anchor, and every guide page is in its navigation.

## Verified before planning (2026-11-29)

| Question | Result |
|---|---|
| Latest Zensical | 0.1.4 on PyPI (2026-11-27), Python 3.11 or later. 0.1.0 shipped 2026-11-05, after 74 `0.0.x` releases; it still releases about weekly, so pin it exactly |
| The usual layout | `zensical new .` creates `zensical.toml` at the repository root, sources in `docs/` (the `docs_dir` default) and a Pages workflow; the build goes to `site/` (the `site_dir` default). MkDocs and Material for MkDocs used the same layout, and so does Zensical's own docs repository |
| Keeping the plans out | `exclude_docs` takes `.gitignore`-style patterns relative to `docs_dir`, one per line; `/plans/` anchors a directory to the root. Excluded files are left out of both `build` and `serve` |
| Link checking | `[project.validation]` with `invalid_links` and `invalid_link_anchors`; `zensical build --strict` reports every issue and then exits 1 |
| GitHub-style callouts | `> [!NOTE]` and the rest render as admonitions with `pymdownx.quotes` and `callouts = true`, so one syntax works on GitHub and on the site |
| Versioned docs | Only through Zensical's fork of `mike`, which it calls transitional until native versioning lands. Not used: the site tracks the latest release |
| Publishing | Zensical documents a Pages workflow: `configure-pages`, `checkout`, `setup-python`, `pip install zensical`, `zensical build --clean`, `upload-pages-artifact`, `deploy-pages`. It advises against caching on CI for now |
| Can the guide move? | Yes. `upgrade-sterling` reads `upgrading.md` from the tag of its own version, so a skill released with the move reads the new path and every installed older skill reads an older tag, which keeps `docs/guide/`. Every other reference is a file in this repository (listed under "Moving the guide") |

## Scope

### In

- The guide moved from `docs/guide/` to `docs/` with `git mv`, and every
  reference to it updated.
- `zensical.toml` at the repository root: `docs_dir = "docs"`,
  `site_dir = "build/site"` (already in `.gitignore`), `exclude_docs` for
  `/plans/` and `/reviews/`.
- An explicit navigation covering every guide page.
- Content moved out of `README.md` into the guide (below), so the site has
  everything and `README.md` becomes a landing page that links to it.
- A docs build on pull requests that touch the guide or the site config,
  in strict mode.
- A deploy workflow on published releases, plus a manual run.
- Dependabot for the Python tooling.
- `README.md`, the Plugin Portal `website` and the agent plugin manifests'
  homepage pointing at the site, once it is live.

### Out

- Versioned docs. Revisit after 1.0 if users ask for older versions' docs;
  the release tags already serve them on GitHub.
- A custom domain, analytics, cookies, comments, a blog.
- Publishing `ROADMAP.md`, `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`,
  the plans or the reviews. The site links to the first four on GitHub.
- Javadoc on the site. The public API is the DSL, documented in
  `configuration.md`.
- Zensical-only Markdown (`!!!` admonitions, content tabs, snippet includes,
  macros, attribute lists). It would show as clutter on GitHub and in raw
  fetches.
- Rewriting the released milestone plans' `docs/guide/` references. They
  record what each release decided, against the layout of the time.

## Decisions

| Decision | Why |
|---|---|
| The guide moves to `docs/`, Zensical's default `docs_dir`; plans stay in `docs/plans/`, excluded | The layout people expect from Zensical and MkDocs, with short paths on GitHub (`docs/adopting.md`). Plans keep their paths, so `CLAUDE.md`, `ROADMAP.md` and the links between plans don't change. Moving the plans out instead would leave nothing to exclude, but churns every reference to them |
| A `DocsTest` check that every `.md` under `docs/` is in the navigation or in an excluded directory | Without it, a new folder under `docs/` is published by accident, or a new page is built but unreachable |
| The build goes to `build/site`, not `site/` | `build/` is already ignored, and it's where Gradle users look for generated files |
| `README.md`'s reference sections move into the guide; `README.md` keeps the overview, requirements, install and first run | The site would otherwise lack the tasks table, the `stlInfo` sample and the agent plugin, or carry a second copy that `DocsTest` must check twice |
| Deploy on a published release, not on each push to `main` | The site describes the version people can install. `main` may document settings not released yet |
| Unversioned, latest only | Versioning needs Zensical's transitional `mike` fork. Pre-1.0 users are told to stay current, and old tags remain browsable on GitHub |
| `balakmran.github.io/sterling` | Nothing to set up or renew |
| GitHub-compatible Markdown only, callouts included | The same file reads well on GitHub, in raw fetches by agents, and on the site |
| Hash-pinned `docs/requirements.txt`, compiled from `docs/requirements.in` | Scorecard's Pinned-Dependencies check flags `pip install` without hashes; Dependabot's pip ecosystem keeps the hashes current. Zensical copies every file under `docs/` to the site, so `exclude_docs` lists them |
| Docs tooling bumps commit as `build(deps):` | `build` releases nothing, and a docs tool can't change a consumer's build |
| No tracking: system fonts, no analytics. The only outside request is the repository widget reading the latest release from GitHub's API | Nothing to disclose and nothing to consent to |

## Layout

```
zensical.toml                  # site config
docs/
├── index.md                   # new: home
├── adopting.md  migrating.md  upgrading.md
├── configuration.md  tasks.md  tools.md  compatibility.md
├── ci.md  ide.md  agents.md  plain-gradle.md
├── sterling-problem-matcher.json
├── requirements.in            # zensical, pinned
├── requirements.txt           # compiled, with hashes
├── plans/                     # excluded
└── reviews/                   # excluded
build/site/                    # output, not committed
```

## Moving the guide

`git mv docs/guide/* docs/`, so history follows each file, then in the same
commit:

| File | Change |
|---|---|
| `sterling-gradle-plugin/build.gradle.kts` | The test task's `docs/guide` input becomes a file tree of `docs/` without `plans/**` and `reviews/**`, so editing a plan doesn't rerun the tests; `sterling.guide` points at `docs/` |
| `DocsTest`, `AgentPluginTest`, `ProblemMatcherTest` | `allGuides()` lists only regular `.md` files: `Files.list` on `docs/` now returns the `plans` and `reviews` directories too. The link checks expect `docs/<page>.md` |
| `.github/workflows/ci.yml` | `docs/plans/*` and `docs/reviews/*` match nothing, ahead of `docs/*`, which sets `docs_tested` |
| `upgrade-sterling/SKILL.md` | The raw URL reads `docs/upgrading.md` at `v<version>` |
| `adopt-sterling` and `fix-sterling-findings` references, `agent-plugins/evals/run.sh` | `docs/guide/x.md` becomes `docs/x.md` |
| `README.md`, `SECURITY.md`, `CONTRIBUTING.md`, `CHANGELOG.md` | Relative links updated. The changelog's old entries link to `main`, so they move with the files |
| `CLAUDE.md`, `.claude/agents/gradle-plugin-reviewer.md`, `docs/plans/agent-plugin.md` | Paths and the layout tree updated; the agent plugin's plan is still a living document |

The move ships in a release like any other commit, so the tag that carries
`docs/upgrading.md` also carries the skill that reads it.

## Content

### Pages

| Page | Source | Content |
|---|---|---|
| `index.md` (new) | `README.md` | Tagline, the tool table, why Sterling, requirements, install, first run, links on |
| `tasks.md` (new) | `README.md` | The tasks table, what a disabled tool does, the tools' own tasks, the `stlInfo` sample |
| `agents.md` (new) | `README.md` | Using Sterling with a coding agent: install commands, VS Code steps, the skills table, updating |
| `adopting.md` | gains README's Spring Boot, brownfield coverage and multi-module paragraphs | where they aren't already covered |
| `configuration.md` | unchanged | already holds the profile table `README.md` repeats |
| the other guide pages | unchanged | |

`index.md` carries the install snippet with the version, between
`x-release-please` markers, and joins `extra-files` in
`release-please-config.json`. `TaglineTest` also checks the tagline in
`index.md`.

### Navigation

```
Home                    index.md
Getting started
  Adopting Sterling     adopting.md
  Migrating             migrating.md
  Upgrading             upgrading.md
Reference
  Configuration         configuration.md
  Tasks                 tasks.md
  The tools             tools.md
  Compatibility         compatibility.md
Guides
  Sterling in CI        ci.md
  IDE setup             ide.md
  Coding agents         agents.md
  Sterling in plain Gradle  plain-gradle.md
```

The repository icon links to GitHub; a footer links the roadmap, changelog,
security policy and contributing guide there.

### `README.md` after the move

Title, badges, tagline, the tool table, a short "why", requirements,
install, first run, a one-line pointer for Spring Boot, brownfield and
multi-module, a profiles sentence linking to the profile table, and a
Documentation list of site links. The `x-release-please` install block
stays.

Links from `README.md` into the guide become site URLs
(`https://balakmran.github.io/sterling/adopting/`). Links inside the guide
stay relative `.md` links, which work on GitHub and which Zensical rewrites.

## Configuration

```toml
[project]
site_name = "Sterling"
site_description = "<pluginDescription>"
site_url = "https://balakmran.github.io/sterling/"
repo_url = "https://github.com/balakmran/sterling"
edit_uri = "edit/main/docs/"
docs_dir = "docs"                   # the default, stated for readers
site_dir = "build/site"
strict = true
exclude_docs = """
/plans/
/reviews/
/requirements.*
"""
nav = [ ... ]                       # as above

[project.validation]
invalid_links = true
invalid_link_anchors = true

[project.markdown_extensions.pymdownx.quotes]
callouts = true
```

Plus theme settings: light and dark palettes following the system, code copy
buttons, system fonts. Exact keys are checked against Zensical's docs when
the file is written. `site_description` is the tagline; `TaglineTest` checks
it.

Heading anchors must match GitHub's, because `README.md`, `CHANGELOG.md`,
`SECURITY.md` and the skills link to them (`upgrading.md#030-to-040`,
`tools.md#new-code-coverage`, `compatibility.md#not-supported`). Check every
such anchor against the built site; configure the `toc` slug function if any
differs.

## Tests

`DocsTest` gains:

- Every `.md` under `docs/` is a `nav` entry or sits in a directory that
  `exclude_docs` lists, and every `nav` entry exists.
- No guide page uses Zensical-only syntax: no line starting with `!!!`, `???`
  or `=== "`, and no `--8<--` snippet markers.
- Every site URL in `README.md` maps to a guide page.
- The `stlInfo` sample check reads `tasks.md` instead of `README.md`; the
  check that `README.md` links every guide page becomes a check that it links
  the site pages.

The Gradle test task adds `zensical.toml` to its inputs.

`zensical build --strict` is the link and anchor check. It runs in CI, not
in `./gradlew build`, so building Sterling doesn't need Python.

## CI and release

- **`ci.yml`:** the `changes` job gains a `docs_site` output, true for guide
  pages under `docs/` (not `docs/plans/` or `docs/reviews/`),
  `zensical.toml` and `docs/requirements*`. A `docs` job runs when it is
  true: `setup-python` 3.x,
  `pip install --require-hashes -r docs/requirements.txt`,
  `zensical build --clean --strict`. It becomes a required check once it has
  run green on a few pull requests; Dependabot's pip bumps auto-merge only
  from then on.
- **`docs.yml` (new):** on `release: published` and `workflow_dispatch` with
  a `ref` input that defaults to the latest release tag. Checks out that ref,
  builds as above, uploads and deploys with `configure-pages`,
  `upload-pages-artifact` and `deploy-pages`. Top-level
  `permissions: contents: read`; the deploy job adds `pages: write` and
  `id-token: write`, in the `github-pages` environment. Every action pinned
  by SHA, as in the other workflows.
- **Dependabot:** a `pip` entry for `/docs`, prefix `build`, 7-day cooldown.
  The existing `github-actions` entry covers the new workflow.
- **Repository settings (maintainer, by hand):** Pages source "GitHub
  Actions"; the `github-pages` environment limited to tags and `main`.
- **First deploy:** no release tag has `zensical.toml` yet, and `docs:`,
  `ci:` and `build:` commits don't cut a release. Run `docs.yml` once by hand
  with `ref: main`, after checking that `git log v0.4.1..main` holds no
  `feat:` or `fix:`, so `main` still documents 0.4.1.
- **`CONTRIBUTING.md`:** how to preview (`zensical serve`), and a release
  checklist line: the docs deploy ran and the site shows the new version.

## Work breakdown

One pull request per row, in order. Each runs
`./gradlew build functionalTestLocal`; none changes plugin behaviour, so
none needs the dogfood run.

| # | Branch | Commits |
|---|---|---|
| 1 | `docs/zensical-plan` | `docs: plan the documentation site` (this plan, linked from `ROADMAP.md`) |
| 2 | `docs/guide-to-docs` | `docs: move the guide from docs/guide to docs` (the `git mv` and every reference, as one commit so no state has broken links) |
| 3 | `docs/guide-from-readme` | `docs: move the tasks, stlInfo sample and agent plugin into the guide`; `test: check the stlInfo sample and tagline in the guide`; `build: version-bump the guide's install snippet` |
| 4 | `build/zensical` | `build: build the guide with Zensical` (config, requirements, nav); `test: check the site navigation and Markdown syntax` |
| 5 | `ci/docs-site` | `ci: build the docs site on pull requests`; `ci: deploy the docs site on release`; `ci: let Dependabot bump the docs tooling` |
| 6 | (by hand) | Pages settings, first deploy from `main`, check the live site |
| 7 | `docs/site-links` | `docs: link the README to the docs site`; `build: point the Plugin Portal and agent plugin at the docs site`; `docs: describe previewing and deploying the site` (`CONTRIBUTING.md`, `CLAUDE.md`, `ROADMAP.md` decision) |

Row 7 waits for row 6, so no link points at a page that isn't live.

## Done when

- `https://balakmran.github.io/sterling/` serves every guide page, with
  search, and its repository widget shows the latest release.
- No file outside `docs/plans/` and `docs/reviews/` refers to `docs/guide/`.
- A pull request with a broken link or anchor in the guide fails the `docs`
  job.
- Publishing a release redeploys the site without a manual step.
- `README.md` links to the site, and the anchors the changelog and the
  skills use resolve on it.
- Scorecard's Pinned-Dependencies and Token-Permissions scores don't drop.

## What changed while building it

- `README.md`'s sections and the tests that read them landed in one commit
  instead of separate `docs:` and `test:` commits, so that each commit builds.
- Setting any Markdown extension replaces Zensical's defaults, so
  `zensical.toml` lists `toc`, `highlight`, `superfences` and `quotes`.
- Zensical's heading ids matched GitHub's for every heading, so no `toc` slug
  function is configured.
- The Python tooling is a uv project at the root (`pyproject.toml`,
  `uv.lock`), not pip-compiled `docs/requirements.txt`: uv runs it locally and
  in CI (`setup-uv`, `uv run --locked`), `uv.lock` carries the hashes, and
  `.python-version` pins Python 3.14, which uv installs when it's missing.
  Dependabot's `uv` ecosystem keeps the lock current.
- Dependabot's uv bumps don't auto-merge until the `docs` job is a required
  check.
- The five pull requests landed together through #77, because `main` requires
  branches to be up to date.

## Open questions

- Does a release created by release-please with the GitHub App token fire
  `release: published` for `docs.yml`? GitHub's rule is that events from
  `GITHUB_TOKEN` don't start workflows and an App token's do, so it should.
  Fallback: a `docs` job in `release.yml` gated on `release_created`, which
  widens that workflow's permissions.
- Should the site also publish an `llms.txt` for coding agents? Not in
  scope; revisit once the agent plugin's skills have to read the docs from
  the site rather than from a release tag.
