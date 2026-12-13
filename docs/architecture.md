# Architecture

## dispatch-of (effects-as-data)

Custom dispatch pattern (NOT Replicant's built-in action system). Components close over `dispatch!` and call it directly with effect maps:

```clojure
(dispatch! {:db      (fn [d] (db/select-post d slug))
            :history :push})
```

Effects execute in deterministic order: `:db`, `:history`, `:animate`, `:theme`, `:copy`, `:toast`, then `:navigate`.

| Effect | Value | What happens |
|--------|-------|--------------|
| `:db` | `(fn [db] db')` | apply `f`, then `swap!` its result under `root-key`; when `f` returns its input, no swap and no render |
| `:history` | `:push` | `pushState` URL from current state |
| `:animate` | `(fn [db] db')` | apply `f` every `tick-ms` until it returns its input; with reduced motion, apply it until then at once |
| `:theme` | `:toggle` | switch `data-theme` on `<body>` between dark and light, and save the choice in `localStorage` |
| `:copy` | `{:text … :then {…} :else {…}}` | write `:text` to the clipboard, then dispatch `:then`; dispatch `:else` when the browser cannot copy |
| `:toast` | message | put the message under `:toast` in the db, and remove it after `toast-ms` |
| `:navigate` | URL | `set!` the browser location, for example to a `mailto:` link |

A page with `generated-by` in its frontmatter uses `:animate` with `db/reveal-page`, which shows one more word per tick the first time the page opens. A later open shows the page whole, until the browser reloads.

## DB layer

Pure `db -> db` updater functions in `db.cljc`. Testable on JVM. All state lives under `:app/me` in the app-db atom.

## Faceted tag filtering

Tags are split into two categories: project tags, one per file in `content/projects/` (e.g. `lasagna-pattern`, `hibou`), and topic tags (everything else). The tag bar renders two rows with distinct styling (amber for projects, blue for topics). The project row shows each project's name, the project with the newest article first. The topic row shows the 5 most used topics and any active one, then a More/Less button for the rest (`topic-groups`).

Filtering uses a set of active tags (`:tag-filters #{}`). `toggle-tag` adds or removes a tag. A project tag replaces the active project, and topics combine with AND logic. The home list, the tag bar and the article count read `listed-posts`, which drops posts with `unlisted: true` in their frontmatter. An unlisted post still opens at its URL. `filtered-posts` returns listed posts matching ALL selected tags. It also keeps only the posts that contain every word of `:search`, in their title, tags, TLDR or content. The search field sets `:search` with `set-search`, and `go-home` clears it. The search is not in the URL. `year-groups` groups them by year for the `<details>` sections: the latest year is open, and every year is open while a filter is active. URLs encode filters as sorted `+`-separated tags: `/tags/analytics+hibou`. Legacy `/tag/x` URLs still parse correctly.

## Shared utilities

`util.cljc` contains cross-cutting text functions (`slugify`, `strip-inline-md`) used by build, UI, and import namespaces. This avoids `build/ -> ui/` cross-module dependencies.

## Site configuration

`config.edn` at project root holds site metadata (author, URLs, RSS feed config). Read at build/macro-expansion time by `config.clj`. Site metadata is embedded in the CLJS bundle via `(config/site-config)` macro in `db.cljc`. Views read it from `(:site db)`.

## Content pipeline

Content lives in `content/` as markdown with YAML frontmatter: posts in `blog/`, one file per project in `projects/`, and one file per page in `pages/`. Media lives in `content/media/`. The `content-data` macro in `md.clj` loads all of it at compile time into one map, `{:posts :projects :pages}`: it parses frontmatter (clj-yaml), extracts TLDRs, validates posts, projects and pages with Malli, sorts projects by their latest listed article, and embeds the map in the JS bundle. A project's tag is the slug of its filename, and a page's route is the slug of its filename (`/tldr`).

Markdown is rendered at runtime in the browser (see `ui/core/markdown.cljc`) via marked + highlight.js, with `mermaid` code blocks rendered as diagrams. Every other code block gets a Copy button: one click handler on the rendered markdown dispatches the `:copy` effect with the code. mermaid is self-hosted and loaded lazily via a `<script>` tag only on pages that contain a diagram, because bundling it would add 4.4MB to `main.js` on every page. `bb js-deps` copies the mermaid bundle from `node_modules` into the gitignored `resources/public/lib/`. `bb dist` then copies that directory into `dist/`. `bb dev`, `bb watch` and `bb build` run `js-deps` first. Diagrams follow the live light/dark theme via a `MutationObserver` on `data-theme`.

Because content is embedded at compile time, changing markdown does not hot-reload on its own. When a shadow watch is running, recompile the macro's namespace (`touch src/loicb/me/ui/core/db.cljc`) to re-expand `content-data` and pick up the new content in the browser.

`bb dist` writes one `index.html` per route (home, each page, each post) from `resources/index-template.html` via `build/html.clj`, each with that page's title, description, Open Graph tags and content. The content is HTML from `md/md->html`, for readers and crawlers that do not run JavaScript. Replicant replaces it on its first render. Netlify serves an existing file before the SPA fallback in `netlify.toml`, so link previews show the right page, and the app routes from the URL as usual.

`bb dist` also writes `_redirects` via `build/redirects.clj`: a 301 from each old article URL in a post's `aliases` frontmatter to that post. Netlify reads `_redirects` before `netlify.toml`, so the 301 runs before the SPA fallback.

`bb dist` also writes `sitemap.xml` with the URL of every static page except unlisted posts, and `robots.txt` that points crawlers to it, via `build/html.clj`, in the same step as the pages.

`bb import-notes` copies `blog/`, `projects/`, `pages/` and `media/` to `content/`, normalizes markdown (strips internal refs, converts `[[wiki links]]` to web links, rewrites `../media/` paths to `/assets/media/`), then runs `copy-assets` so imported media is published to `resources/public/assets/media/` and renders in dev.
