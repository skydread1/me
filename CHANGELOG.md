# Changelog

All notable changes to www.loicb.dev are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.12.0] - 2026-12-13

### Added

- A post can be unlisted. It still opens at its URL, but the article list, the sitemap and the RSS feeds skip it.

### Changed

- Apex Domain to Subdomain Redirect, Card Game APIs in Clojure, Date and Time in Clojure with Tick, Testing in Clojure - Tools and Techniques, Gaming Stats Aggregation with Rama, Email Privacy with Custom Domains and Aliases and Password Security - Managers and Two-Factor Authentication show their hand-written text again, with fixes.
- Clojure Monorepo with Babashka, rewritten by hand.
- Links to Building a Pure Data API with Lasagna Pattern, Clojure Protocols and the Decorator Pattern, Pull Playground - Interactive Pattern Learning, Flybot.sg - A Full-Stack Clojure Web App, Managing Web App Modes with Fun-Map in Clojure and From Functions to Data - Evolving a Pull-Pattern API open Pull Pattern in Clojure. It shows a short note until the article is written. The article list skips it until then.
- The article list skips Hot Reload for Clojure in Unity until its rewrite by hand is done.
- A hand-written Now page replaces the TLDR page. Links to /tldr open the home page.

### Removed

- Monte Carlo Tree Search for Card Games in Clojure, Building Claude Code Plugins for the Team and Hibou - An Attempt at a Generic Analytics Platform with Rama. Their links open the home page.

## [0.11.0] - 2026-12-11

### Added

- Search engines and readers without JavaScript see the content of every page. Before, they saw only "Loading...".
- A sitemap and a robots.txt help search engines find every article.
- Code blocks have a Copy button.
- A search field filters the articles by title, tags and content.

### Changed

- The table of contents sits in a sidebar on wide screens and highlights the current section. On phones it starts collapsed.
- Links to MAGIC Compiler and Nostrand Integration open Evolution of the MAGIC Compiler.
- Links to Porting a Clojure Library to the CLR open Evolution of the MAGIC Compiler.
- Testing a Clojure Library on Three Compilers is now part of Magic Compiler tested Against 33 Real Libraries. Its old page links there.
- Magic Compiler tested Against 33 Real Libraries and Rich Comment Tests on the CLR, rewritten by hand to read better.
- Hot Reload for Clojure in Unity shows a short note until its rewrite by hand is done. The RSS feeds drop it until then.

## [0.10.0] - 2026-12-11

### Changed

- Links to Making Magic stable open Evolution of the MAGIC Compiler.
- Drift Checks for a Self-Hosting Compiler, rewritten by hand to read better.

## [0.9.1] - 2026-12-09

### Changed

- Evolution of the MAGIC Compiler, rewritten by hand to read better. Making Magic stable is now its last section. Its old page links there.

## [0.9.0] - 2026-12-06

### Changed

- The email button copies the address. It opens a mail app when the browser cannot copy.
- A calmer mist blue and slate palette, in light and dark mode.

### Fixed

- The TLDR animation played again when you left the page before its end.
- Active tags in dark mode had white text on light blue, which was hard to read.
- The Authy link in the password security article led to a missing page.
- The Portfolio project description showed as a code block.

## [0.8.0] - 2026-12-06

### Added

- Four MAGIC articles.
- A TLDR page and an Open Source page, linked from the header.
- Project descriptions above a project's articles, with its repos or a closed source label.
- Link previews with the article title, summary and logo.
- Articles grouped by year.
- Reading time on articles.
- An email button in the header.
- Frontmatter checks for projects and pages.

### Changed

- Refreshed six articles.
- A new home page intro. The highlights link to their tag.
- The topic filter shows the 5 most used topics, and a More button shows the rest.
- One project tag at a time, shown with the project name.
- Smaller text, header and profile on phones.
- The browser tab shows the article title.

### Fixed

- Article dates and the header name broke over two lines on phones.
- A URL with a trailing slash opened an empty page.
- Inline code was smaller than the text, and used the default font in summaries.
- The import skips code when it rewrites media paths.

## [0.7.1] - 2026-09-17

### Fixed

- The Rich Comment Tests on the CLR article claimed neither RCT dependency runs on the CLR. It now says tools.namespace is ported, and that MAGIC alone cannot load it.

## [0.7.0] - 2026-09-17

### Added

- Two articles: testing the MAGIC compiler against 33 real libraries, and running rich comment tests on the CLR.

### Changed

- Refreshed the Making Magic Stable and Drift Checks articles.

## [0.6.2] - 2026-08-24

### Changed

- Refreshed the Making Magic Stable and Drift Checks articles.

## [0.6.1] - 2026-07-04

### Fixed

- Repo links under a post ran into each other. They now sit apart, each with a GitHub icon.

## [0.6.0] - 2026-07-03

### Changed

- Refreshed the articles and renamed the Hibou post.

### Fixed

- `bb import-notes` publishes imported media to the public assets directory, so images render in dev.
- The import skips code fences when it strips vault-internal references.

## [0.5.0] - 2026-07-01

### Changed

- The git workflow articles draw their diagrams with mermaid.

### Fixed

- A wide table scrolls inside its own box instead of pushing the page sideways.

## [0.4.0] - 2026-06-27

### Added

- ` ```mermaid ` code blocks render as diagrams. Toggling the theme redraws them.
- Two articles on MAGIC stability.

## [0.3.0] - 2026-05-13

### Added

- Anchor links on article headings.
- A dotfiles article.

### Changed

- Polished the CSS.

### Fixed

- The `posts-data` macro reads the filesystem on every build, so an edited post reaches the browser without a clean.

## [0.2.0] - 2026-03-25

### Added

- Faceted tag filtering. Project tags and topic tags render in two rows, and selected tags combine with AND.
- A table of contents on blog posts, with anchor links and back-to-top.
- Profile highlights, with the years of experience computed from a start date.
- Two articles, and project tags across the imported ones.

## [0.1.3] - 2026-03-01

### Fixed

- Wiki-link conversion skips code blocks and drops the `.md` extension. Articles reimported with the corrected links.

## [0.1.2] - 2026-02-23

### Fixed

- RSS feeds render GFM tables.

## [0.1.1] - 2026-02-22

### Fixed

- The logo and favicon reach `dist/`, so the deployed site shows them.

## [0.1.0] - 2026-02-22

### Added

- Portfolio SPA with a blog, RSS feeds, tag links, a sticky header and a version footer.
- Articles imported from the Obsidian vault.
- CI and deploy workflows.
