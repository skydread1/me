<h1 align="center">
    <a href="https://www.loicb.dev/" target="_blank" rel="noopener noreferrer"><img src="./resources/public/logo.png" alt="loicb.dev" width="28" height="28" style="vertical-align: middle;"></a>
    www.loicb.dev
</h1>

<div align="center">
    <a href="https://www.loicb.dev/"><img src="https://img.shields.io/badge/www.loicb.dev-live-blue" alt="Website"></a>
    <a href="https://clojure.org/"><img src="https://img.shields.io/badge/clojure-v1.12.4-blue.svg" alt="Clojure"></a>
    <a href="https://clojurescript.org/"><img src="https://img.shields.io/badge/clojurescript-v1.12.42-blue.svg" alt="ClojureScript"></a>
    <a href="https://github.com/skydread1/me/actions/workflows/ci.yml"><img src="https://github.com/skydread1/me/actions/workflows/ci.yml/badge.svg" alt="Test"></a>
    <a href="https://github.com/skydread1/me/actions/workflows/deploy.yml"><img src="https://github.com/skydread1/me/actions/workflows/deploy.yml/badge.svg" alt="Deploy"></a>
    <a href="https://github.com/skydread1/me/blob/main/LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue.svg" alt="License"></a>
</div>

<br>

Personal portfolio and blog. Built with ClojureScript, [Replicant](https://github.com/cjohansen/replicant), and shadow-cljs.

Static SPA — no server. Blog content is embedded at compile time. Deployed to [Netlify](https://www.netlify.com/).

## Documentation

- [docs/architecture.md](docs/architecture.md): dispatch-of, db layer, tag filtering, content pipeline
- [CONTRIBUTING.md](CONTRIBUTING.md): issues, branches, pull requests, commits
- [CHANGELOG.md](CHANGELOG.md): released changes

## Features

- **Projects**: one markdown file per project in `content/projects/`. Selecting its tag shows its description above its articles.
- **Faceted tag filtering**: two-dimensional filtering, one project at a time, and topics combined with AND logic. Click a tag again to deselect it. URL encodes active filters as sorted `+`-separated tags (e.g. `/tags/analytics+hibou`) for shareable, canonical links.
- **Search**: a search field keeps the articles that contain every word typed, in their title, tags, TLDR or content. It combines with the tag filters.
- **Year sections**: articles grouped by year in native `<details>`, the latest year open.
- **Pages**: one markdown file per page in `content/pages/`, linked from the header. A page Claude wrote, such as the TLDR page, appears word by word the first time it opens, like a chat reply.
- **Table of contents**: auto-generated from h2/h3 headings, with smooth-scroll anchor links and back-to-top. On wide screens it sits in a sticky sidebar beside the article and highlights the section being read. On narrow screens it sits above the article, collapsed in a native `<details>`.
- **Dark/light theme** — toggle with localStorage persistence.
- **RSS feeds** — per-article feed membership via frontmatter (`rss-feeds: [all, clojure]`).
- **Compile-time content**: posts, projects and pages embedded in the JS bundle via a macro. No server, no API calls.
- **Static pages**: `bb dist` writes one `index.html` per route with that page's title, description, Open Graph tags and content. Link previews show the right page, and readers and crawlers without JavaScript see the content. The preview image is the logo.
- **Sitemap**: `bb dist` writes `sitemap.xml` with every page, and `robots.txt` that points crawlers to it.
- **Obsidian import** — `bb import-notes` normalizes vault markdown (wiki links, media paths, internal refs) for the web.

## Stack

| Layer | Technology |
|-------|------------|
| UI | [Replicant](https://github.com/cjohansen/replicant) (hiccup-based, no virtual DOM) |
| Build | [shadow-cljs](https://github.com/thheller/shadow-cljs) via [Babashka](https://babashka.org/) tasks |
| Markdown | [marked](https://github.com/markedjs/marked) + [highlight.js](https://highlightjs.org/) (browser-side) |
| Validation | [Malli](https://github.com/metosin/malli) (compile-time schema checks) |
| RSS | [commonmark-java](https://github.com/commonmark/commonmark-java) + [clj-rss](https://github.com/yogthos/clj-rss) |
| Config | EDN ([clj-yaml](https://github.com/clj-commons/clj-yaml) for frontmatter) |
| Hosting | [Netlify](https://www.netlify.com/) with Image CDN |

## Prerequisites

- [Java](https://adoptium.net/) 21+
- [Clojure CLI](https://clojure.org/guides/install_clojure)
- [Babashka](https://github.com/babashka/babashka#installation)
- [Node.js](https://nodejs.org/) 18+

## Development

```bash
bb dev
```

This starts an nREPL with shadow-cljs middleware. Connect your editor, then in the REPL:

```clojure
(start!)        ; starts shadow-cljs server + watches :app build
                ; dev server at http://localhost:3000
```

Other REPL helpers: `(stop!)`, `(cljs-repl!)`, `:cljs/quit`.

For a standalone dev server without REPL:

```bash
bb watch        ; shadow-cljs watch on port 3000
```

## Content

Blog posts are markdown files with YAML frontmatter in `content/blog/`. Projects are one markdown file each in `content/projects/`: the filename is the project name and its slug the project tag. A project with `repos` frontmatter shows as open source, one without as closed source. Pages are one markdown file each in `content/pages/`: the filename is the page title and its slug the route. A page Claude wrote has `generated-by`, `generated-from` and `date` frontmatter for its credit line, and `layout: cards` shows its list items as cards. A page's `description` frontmatter is its link preview text, and the bio is the default. `nav` is a shorter header link text. Media (images) lives in `content/media/`.

### Importing from Obsidian

```bash
bb import-notes /path/to/vault/Articles
```

The articles directory should contain:
- `blog/` — markdown files with YAML frontmatter
- `projects/` (optional): one markdown file per project, with optional `repos` frontmatter
- `pages/` (optional): one markdown file per page
- `media/` (optional) — images referenced by posts

The import normalizes Obsidian-flavored markdown: converts `[[wiki links]]` to standard web links, rewrites relative media paths, and strips vault-internal sections.

### Frontmatter format

```yaml
---
date: 2026-02-20
tags:
  - clojure
  - architecture
rss-feeds:
  - clojure
  - all
repos:
  - [repo-name, "https://github.com/..."]
aliases:
  - Old Article Title
---
```

The filename becomes the post title and URL slug (e.g. `Getting Started with Replicant.md` becomes `/blog/getting-started-with-replicant`).

`aliases` lists the titles of the articles this post replaces. Delete the old files. Each old URL then redirects to this post with a 301.

With `unlisted: true`, a post still opens at its URL, but the home list, the tag bar, the static home page, the sitemap and the RSS feeds skip it. Use it for a placeholder.

## Testing

```bash
bb test
```

Uses [Rich Comment Tests](https://github.com/RobertLuo1/rich-comment-tests) (RCT). All source files are `.cljc` so tests run on the JVM without a browser.

Every new db updater, history function or build helper gets an RCT test directly below it.

## Build & Deploy

```bash
bb dist
```

Produces a `dist/` directory with all static files:
- One `index.html` per route (home, each page, each post) with a cache-busted JS reference and the page's title, description and Open Graph tags
- Optimized JS bundle (`:advanced` compilation)
- CSS, media assets, RSS feeds
- `_redirects`: a 301 from each post alias to its post

### Deploy pipeline

`bb dist` runs: `bb build` (shadow-cljs release + asset copy) -> `bb rss` (feed generation) -> static file assembly.

Netlify serves the `dist/` directory. Config in `netlify.toml` handles SPA routing (fallback to `index.html`) and Image CDN optimization for media.

## Project Structure

```
config.edn                    Site metadata, RSS feed config
build.clj                     tools.build entry point
bb.edn                        Babashka task definitions
shadow-cljs.edn               shadow-cljs build config
netlify.toml                  Netlify deploy + image CDN config

content/
├── blog/                     Markdown posts (YAML frontmatter)
├── projects/                 One markdown file per project
├── pages/                    One markdown file per page
└── media/                    Images referenced by posts

src/loicb/me/
├── config.clj                Reads config.edn, provides site-config macro
├── util.cljc                 Shared utilities (slugify, strip-inline-md)
├── build/
│   ├── md.clj                Content loader, content-data macro, Malli schemas
│   ├── html.clj              Per-route HTML pages for dist/
│   ├── redirects.clj         Netlify _redirects from post aliases
│   ├── rss.clj               RSS feed generator
│   └── import.clj            Obsidian markdown normalization
└── ui/
    ├── core.cljc             Entry point, dispatch-of, rendering
    └── core/
        ├── db.cljc           Pure state updaters (db -> db)
        ├── history.cljc      URL routing (state <-> path)
        └── views.cljc        Replicant components (defalias)

dev/
└── user.clj                  REPL helpers
```

## All Tasks

| Task | Description |
|------|-------------|
| `bb dev` | Start nREPL with shadow-cljs middleware |
| `bb watch` | Start shadow-cljs dev server (standalone) |
| `bb test` | Run RCT tests on JVM |
| `bb import-notes <dir>` | Import articles from Obsidian vault |
| `bb copy-assets` | Copy media to public serving directory |
| `bb js-deps` | Install JS dependencies, copy the mermaid bundle to `resources/public/lib` |
| `bb build` | Compile optimized JS bundle |
| `bb rss` | Generate RSS feeds |
| `bb dist` | Full production build |
| `bb clean` | Remove all build artifacts |
| `bb fmt-check` | Check code formatting |
| `bb fmt-fix` | Fix code formatting |
| `bb outdated` | Show outdated dependencies |

## deps.edn aliases

| Alias | Purpose |
|-------|---------|
| `:dev` | nREPL + CIDER + kaocha + RCT |
| `:cljs` | shadow-cljs |
| `:rct` | RCT test runner (standalone, no dev deps) |
| `:build` | tools.build for RSS generation |
| `:kaocha` | Kaocha test runner |
| `:cljfmt` | Code formatting |
| `:outdated` | Dependency checker |

## License

See [LICENSE](LICENSE).
