---
tags:
  - clojure
  - dotnet
  - clr
  - testing
  - devops
  - magic
date: 2026-12-05
repos:
  - [ci-clj-clr, "https://github.com/flybot-sg/ci-clj-clr"]
  - [clojure-clr, "https://github.com/flybot-sg/clojure-clr"]
  - [magic, "https://github.com/flybot-sg/magic"]
rss-feeds:
  - all
  - clojure
---
## TLDR

Our Clojure libraries run on the JVM, on [MAGIC](https://github.com/flybot-sg/magic) and on [ClojureCLR](https://github.com/clojure/clojure-clr). One CI image holds the three compilers, and a library's CI runs its tests on each. When two of them disagree, the JVM result decides which one has the bug.

## Two CLR compilers, and no way to know which one is wrong

Our client's game logic is a set of Clojure libraries. They run on a JVM server, and inside a Unity game. In Unity, our setup was for years: develop with [ClojureCLR](https://github.com/clojure/clojure-clr), ship with [MAGIC](https://github.com/flybot-sg/magic) (see [Hot Reload for Clojure in Unity](https://www.loicb.dev/blog/hot-reload-for-clojure-in-unity)).

So one library had to give the same result on three compilers. A library that passed its tests on MAGIC could still fail in the Editor, on ClojureCLR. And when the two CLR compilers gave different results, nothing said which one was wrong.

## One CI image: JVM Clojure, MAGIC and ClojureCLR

Three compilers need three toolchains, and I did not want to install them in each repository's CI. So I built [ci-clj-clr](https://github.com/flybot-sg/ci-clj-clr), a public Docker image that holds all of them.

| Target  | Compiler    | Command          |
| ------- | ----------- | ---------------- |
| `jvm`   | JVM Clojure | `clojure -X:test` |
| `magic` | MAGIC       | `nos test`        |
| `cljr`  | ClojureCLR  | `cljr -X:test`    |

Each image tag pins one MAGIC release and one ClojureCLR build. So a test run is reproducible later, and an upgrade is one tag change. Each MAGIC release ships a new image.

## The JVM result decides

JVM Clojure is the reference. So when MAGIC and ClojureCLR disagree, the test on the JVM says which one is wrong. The diagram below shows the rule.

```mermaid
flowchart TD
    t["one test, three compilers"] --> q{"do MAGIC and<br/>ClojureCLR agree?"}
    q -->|"yes, and with the JVM"| ok["pass"]
    q -->|"no"| jvm["compare each one<br/>with the JVM result"]
    jvm --> fm["MAGIC differs:<br/>fix MAGIC"]
    jvm --> fc["ClojureCLR differs:<br/>fix our fork"]
    q -->|"yes, but not with the JVM"| both["fix both"]
```

The third case is real. `clojure.datafy` called the wrong method on both CLR compilers. I fixed it in MAGIC first, and the same bug then showed in ClojureCLR.

## Our ClojureCLR fork

We could fix MAGIC, because we maintain it. For ClojureCLR we needed a place for our fixes. So we forked it: [flybot-sg/clojure-clr](https://github.com/flybot-sg/clojure-clr). My colleague [Parth](https://github.com/parth-io) made its first releases, and we both contribute to it.

### What we fixed

The fork is ClojureCLR 1.11, plus three kinds of change:

- **Backports that `cljr` needs.** The `cljr` CLI expects a newer ClojureCLR, so the fork carries the parts that it uses.
- **Backports of later fixes.** David Miller fixed some of these bugs after 1.11. For example, `(symbol :foo)` threw an exception, and a printed stack frame did not name the code that ran.
- **Our own fixes.** We found them when we ran ClojureCLR next to MAGIC and the JVM.

Some examples of our own fixes, each one to match JVM Clojure:

- `clojure.string/split` drops trailing empty strings.
- `sort` is stable, and accepts a comparator that returns a boolean.
- `spit` truncates the file that it overwrites.
- A string, a map and a record hash to the JVM's value, in every process.

The [release notes](https://github.com/flybot-sg/clojure-clr/releases) list every change.

### Why it is on 1.11

MAGIC supports Clojure 1.10, and upstream ClojureCLR develops on 1.12 and later. We chose 1.11 because it was the closest version to MAGIC that our client was already using. I also expected MAGIC to reach 1.11 sooner, in vain. The fixes came first, so MAGIC is still on 1.10.

## How a library uses the image

A library's CI has one job per compiler. This is the GitLab form:

```yaml
image: ghcr.io/flybot-sg/ci-clj-clr:<version>

test-jvm:
  script: clojure -X:test

test-magic:
  script: nos test

test-cljr:
  script: cljr -X:test
```

The library needs a `deps-clr.edn` for the two CLR jobs. [Porting a Clojure Library to the CLR](https://www.loicb.dev/blog/porting-a-clojure-library-to-the-clr) shows that file.

We use the image for the libraries that ship in our client's games. For our open-source libraries we do not: their CI installs the official ClojureCLR and runs `cljr -X:test`. Public libraries are usually ported for ClojureCLR, not for MAGIC.

## What happens to the fork next

The fork exists because the Unity Editor ran ClojureCLR. Since v0.14.0 the Editor can run MAGIC. Once our client's team confirms it, the Unity package will ship MAGIC alone, and our games will not need the fork anymore.

The method stays. A CLR compiler is easier to trust when a second one and the JVM check its results. [Magic Compiler tested Against 33 Real Libraries](https://www.loicb.dev/blog/magic-compiler-tested-against-33-real-libraries) shows the same method on a whole set of libraries.