---
tags:
  - obsidian
  - web
  - portfolio
date: 2026-02-19
repos:
  - [me, "https://github.com/skydread1/me"]
rss-feeds:
  - all
---
## TLDR

My Obsidian vault is the single source of truth for my blog [loicb.dev](https://www.loicb.dev): articles, project descriptions and pages live next to the working notes that informed them, and the website ([open source](https://github.com/skydread1/me)) only renders them. The frontmatter is the schema, and the TLDR section becomes the home page preview and the RSS description. One mermaid block renders in Obsidian while I write and on the site, in light and dark mode.

## Context

Every article on [loicb.dev](https://www.loicb.dev) started as notes: debugging sessions, architecture decisions, project retrospectives. In most blog setups the published post lives in a different tool from those notes, so nothing links the article to the research behind it.

I wanted both in the same place, linked to each other and visible in the same graph. So the articles stay in the vault, and the website only reads the markdown and renders it.

In this article I will show how the vault is organized for publishing, how frontmatter and the TLDR section drive the website build, how projects and pages come from the same vault, and how mermaid lets one diagram source render everywhere.

## Vault structure

Two vault directories matter for this article, one published, one private:

```
dev-notes/
├── Articles/
│   ├── blog/          # Published article sources
│   ├── projects/      # One file per project
│   ├── pages/         # One file per site page
│   └── media/         # Images organized by article topic
├── Notes/             # Technical notes and learnings (never deployed)
└── CLAUDE.md          # Vault conventions
```

This tree is only a slice of the vault. The full vault holds much more (company docs, private work notes, dev logs), and [Claude Code and Obsidian for Note-Taking](https://www.loicb.dev/blog/claude-code-and-obsidian-for-note-taking) covers how the whole thing is organized and maintained.

`Articles/blog/` contains the markdown files that become blog posts. They are public-facing, so I review them for sensitive content before publication: no internal URLs, no credentials, no client-specific details. `Notes/` holds the working knowledge: quick references, gotchas, investigation results. Notes are never deployed.

Articles and notes are both plain markdown files in the same vault, so they share the same graph view, the same search, the same backlinks panel. The only difference is the directory, which decides whether a file gets published.

One convention keeps the two worlds aligned: **the filename is the title**. Obsidian displays the filename as the note title (so notes carry no H1 heading), and the website derives both the post title and its URL slug from that same filename. `Deploying a Clojure App to AWS with App Runner.md` becomes `/blog/deploying-a-clojure-app-to-aws-with-app-runner`. So an article has no `title` field.

## Articles as connected notes

Every article ends with an `## Internal refs` section, wiki links to the vault notes that informed it:

```markdown
## Internal refs

- [[OIDC Trust Policies]]
- [[App Runner Pricing]]
- [[Datahike Migration]]
```

In Obsidian, these links create edges in the graph view, so published articles and private notes show up as one connected graph instead of two separate collections. The diagram below shows the shape for that example, an article about an AWS deployment:

```mermaid
flowchart TD
    subgraph pub["Articles/blog/"]
        art["Deploying to AWS<br/>(published article)"]
    end
    subgraph priv["Notes/"]
        n1["OIDC trust<br/>policies"]
        n2["App Runner<br/>pricing"]
        n3["Datahike<br/>migration"]
    end
    art --> n1
    art --> n2
    art --> n3
```

The whole `Internal refs` section is stripped at import time, so the published post never exposes private notes. But the trail stays in the vault: when I open an article in Obsidian, the backlinks panel shows the raw research behind it and every other note that references it.

Several articles started as notes that grew into something publishable. In that case the article goes to `Articles/blog/`, the original notes stay in `Notes/`, and `Internal refs` links back to them.

A wiki link in the article body behaves differently: it survives import, converted into a regular web link to the target's blog page. So body links must point to other published articles, while `Internal refs` can point anywhere in the vault.

## Frontmatter as schema

Every article carries YAML frontmatter that doubles as the schema for the website build:

```yaml
---
tags:
  - clojure
  - aws
date: 2026-02-17
repos:
  - [lasagna-pattern, "https://github.com/flybot-sg/lasagna-pattern"]
rss-feeds:
  - clojure
  - all
---
```

| Field | In the vault | On the website |
|-------|--------------|----------------|
| `tags` | Obsidian search, filtering | Topic and project filters on the home page |
| `date` | Chronological context | Sort order, display date |
| `repos` | Quick reference to related code | GitHub links on the article page |
| `rss-feeds` | Publication metadata only | Which RSS feeds include the post |

The site validates this at compile time with a [Malli](https://github.com/metosin/malli) schema. A missing or malformed field fails the build with an error naming the file, so a broken post can never reach production.

Tags follow a taxonomy documented in the vault's `CLAUDE.md` (languages, platforms, concepts, tools), and the same taxonomy applies to articles and notes. One vocabulary covers the whole vault, which also keeps the Obsidian graph coherent across all types of notes.

## TLDR extraction

Every article opens with a `## TLDR` section, one to three sentences summarizing it. The build extracts that section and reuses it in three places:

- the **vignettes** on the home page, the preview shown under each post title
- the description of each item in the RSS feeds
- the description in the link preview, when someone shares the article's URL

The extraction is a [single regex](https://github.com/skydread1/me/blob/main/src/loicb/me/build/md.clj): everything between the `## TLDR` heading and the next `##` becomes the post summary; the rest becomes the body. I write the summary once, in the article itself, and the build reuses it. The article is self-contained: frontmatter for structured data, TLDR for the summary, body for the content.

## Projects and pages

The rest of the site's text comes from two more directories next to `blog/`. The same convention applies: the filename is the name, and its slug is the address.

| Directory | One file is | The filename gives | The body is |
|---|---|---|---|
| `Articles/projects/` | a project | the project's name, and its slug is the project tag: `Lasagna Pattern.md` is the `lasagna-pattern` tag | the description of the project |
| `Articles/pages/` | a page linked from the site header | the page's title, and its slug is the route: `Open Source.md` is `/open-source` | the page |

A **project** is a tag with a description. An article joins a project by carrying its tag. When a reader selects that tag on the home page, the site shows the description above the project's articles. A project file with `repos` in its frontmatter shows as open source, with links to its repositories, and a file without it shows as closed source. So a new project on the site is one new file in the vault, with no change to the site's code.

A **page** needs no frontmatter. Two optional fields change how it renders:

- `layout: cards` shows each list item as a card. The Open Source page uses it for its repositories.
- `generated-by`, with `generated-from` and `date`, marks a page that Claude wrote. The site prints them as a credit line, and the text appears word by word, like a chat reply. I review such a page before I publish it.

## Mermaid as the diagram format

For a long time my article diagrams were PNG exports from a drawing tool. That is the wrong format for a text-based pipeline: the source lives in some other tool, the export goes stale the moment the article changes, and the image ignores the reader's light or dark theme.

[Mermaid](https://mermaid.js.org/) fixes all three, because it is a text format that markdown tools have broadly standardized on. The diagram is a fenced code block inside the article, so it versions with the prose, and the same block renders everywhere:

- **Obsidian** renders it in preview while I write
- **the website** renders it with a self-hosted mermaid v11, loaded lazily only on pages that contain a diagram, and re-rendered live when the reader toggles light and dark mode
- **Notion** renders it too, which matters for the work content I publish there

The one rule I follow is theme safety, no hardcoded colors, because the same source must stay legible on both light and dark backgrounds.

## From vault to page

The diagram below shows the full path from vault to rendered page:

```mermaid
flowchart TD
    vault["Vault<br/>Articles/blog, projects, pages"] -->|"bb import-notes"| content["content/<br/>normalized markdown"]
    content -->|"content-data macro<br/>compile time"| bundle["JS bundle<br/>markdown + metadata"]
    bundle -->|"marked + highlight.js<br/>+ mermaid, runtime"| page["Rendered page"]
```

The pipeline has two distinct steps:

1. **Import.** A [Babashka](https://babashka.org/) task, `bb import-notes <articles-dir>`, copies articles, projects, pages and media from the vault into the site repo and converts the Obsidian syntax to standard markdown: it strips `Internal refs`, converts `[[wiki links]]` to web links, and rewrites `../media/` paths to the site's asset paths. The conversion skips code blocks, so a Clojure destructuring form like `[[a b]]` in a snippet does not turn into a link.

2. **Build.** At compile time, a Clojure macro reads every markdown file, parses the frontmatter, extracts the TLDR, validates each article against the Malli schema, and embeds the raw markdown in the JS bundle. Rendering happens at runtime in the browser with [marked](https://github.com/markedjs/marked) and [highlight.js](https://highlightjs.org/), plus mermaid for diagram blocks.

This separation means:

- authoring happens entirely in Obsidian (or through Claude Code)
- the website has no CMS, no database, no API: it is a static SPA with all content embedded at compile time
- content and presentation are decoupled, so I can redesign the site without touching an article
- the site is replaceable: the import output is standard markdown with YAML frontmatter, which generators like Hugo or Astro also read

**Markdown is the contract.** The vault owns the content; the site owns the rendering.

The site itself is a ClojureScript SPA built with [Replicant](https://github.com/cjohansen/replicant) and [shadow-cljs](https://github.com/thheller/shadow-cljs), hosted on Netlify. `bb dist` produces a static `dist/` directory ready for hosting: the release JS bundle, the RSS feeds, the media assets, and one `index.html` per route. Each HTML file is the same SPA shell with its own title and description, so a shared link previews with the article's title and TLDR.

Once an article is written, publishing it takes two commands: `bb import-notes` copies it into the site repo, and `bb tag` tags a release once the import is committed. The tag starts a [GitHub Actions workflow](https://github.com/skydread1/me/blob/main/.github/workflows/deploy.yml) that builds the site and deploys it to Netlify.