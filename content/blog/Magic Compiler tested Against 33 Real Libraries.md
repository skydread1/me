---
tags:
  - clojure
  - dotnet
  - clr
  - compiler
  - testing
  - devops
  - magic
date: 2026-09-14
repos:
  - [magic-conformance, "https://github.com/flybot-sg/magic-conformance"]
  - [ci-clj-clr, "https://github.com/flybot-sg/ci-clj-clr"]
  - [clojure-clr, "https://github.com/flybot-sg/clojure-clr"]
  - [magic, "https://github.com/flybot-sg/magic"]
rss-feeds:
  - all
  - clojure
---
## TLDR

Our client depends on more than 30 Clojure libraries that must compile to the CLR and run in Unity, and most of them are private. [magic-conformance](https://github.com/flybot-sg/magic-conformance) is the public runner: it reads a list of libraries, then builds and tests each one on both CLR compilers inside a dedicated [image](https://github.com/flybot-sg/ci-clj-clr). Our private list uses it to check every [MAGIC](https://github.com/flybot-sg/magic) release, and as of MAGIC v0.14.0 all of them pass.

## A compiler fix can break a library that worked before

Our client's game logic is a set of Clojure libraries. They run on a JVM server, and inside a game built with [Unity](https://unity.com/), a game engine that runs .NET code. So the same libraries must compile to .NET, and they do it on two compilers: [MAGIC](https://github.com/flybot-sg/magic) for the game that ships, and [ClojureCLR](https://github.com/clojure/clojure-clr), David Miller's port of Clojure to .NET, in the Unity Editor. The next section explains why there are two.

Those libraries had all been partly ported to the CLR in the past, with a lot of workarounds for compiler bugs. While [making MAGIC stable](https://www.loicb.dev/blog/evolution-of-the-magic-compiler), I removed each workaround, reproduced the bug behind it, and fixed its root cause in MAGIC.

Each of those fixes could break a library that already worked. So I kept a list of the ported libraries, with one command to build and test all of them after a fix. **Conformance** is what that command checks: a library builds and passes its own tests on a CLR compiler, as it does on the JVM.

## Why two CLR compilers

The first reason is that MAGIC was not stable enough to compile code directly in Unity, so I wanted to focus on fixing MAGIC and bringing it to support Clojure 1.10 at least. But our client wanted [hot reload](https://www.loicb.dev/blog/hot-reload-for-clojure-in-unity) in their Unity Editor, so they were using ClojureCLR there. However, ClojureCLR cannot ship a game, because it uses the [DLR](https://learn.microsoft.com/en-us/dotnet/framework/reflection-and-codedom/dynamic-language-runtime-overview), which generates code at run time, and an iOS game is not allowed to do that ([details](https://github.com/flybot-sg/magic/blob/main/docs/why-magic.md)). So they were using MAGIC to ship. I had to ensure that both ClojureCLR and MAGIC can compile all the libs used by the client and pass their tests.

That ClojureCLR is our own [fork](https://github.com/flybot-sg/clojure-clr), on an old version, 1.11. We had no choice: MAGIC supports Clojure 1.10, so the Editor needs the ClojureCLR version closest to it, and upstream ClojureCLR has moved on to 1.12 and later. So the fork is where we fix what our client hits in the Editor: our own fixes, and backports of fixes that David Miller made after 1.11.

Secondly, ClojureCLR has been maintained for years and is ahead of MAGIC on the port of Clojure: its recent releases follow each Clojure release by about a week. So I can compare MAGIC's output with ClojureCLR's to detect bugs in either compiler. If they differ and it is a ClojureCLR bug, I fix it in our fork. If it is a MAGIC bug, I fix it in MAGIC.

## The parts

Three things make a run:

- **The runner**, [magic-conformance](https://github.com/flybot-sg/magic-conformance), is a [Babashka](https://babashka.org/) script.
- **The manifest**, `libs.edn`, is the list of libraries to test, each with its git URL.
- **The image**, [ci-clj-clr](https://github.com/flybot-sg/ci-clj-clr), carries JVM Clojure, MAGIC and our ClojureCLR fork. Each tag pins one MAGIC release and one ClojureCLR build, and every MAGIC release ships a new image. [Testing a Clojure Library on Three Compilers](https://www.loicb.dev/blog/testing-a-clojure-library-on-three-compilers) describes it.

So your repo needs two files: a `bb.edn` with one dependency on the runner, and the list of your libraries. The diagram below shows what one command then does with them:

```mermaid
flowchart LR
    subgraph repo["your repo"]
        bb["bb.edn<br/>one dependency:<br/>magic-conformance"]
        libs["libs.edn<br/>your libraries,<br/>public or private"]
    end
    bb --> run["bb check-all<br/>clones each library"]
    libs --> run
    subgraph image["ci-clj-clr image"]
        magic["MAGIC<br/>nos build + nos test"]
        clr["ClojureCLR<br/>cljr -X:test"]
    end
    run --> magic
    run --> clr
    magic --> res[("results.edn<br/>PASS or FAIL<br/>per library")]
    clr --> res
```

Our own repo is built that way: those two files, plus a `conformance.edn` that names the MAGIC version, and the recorded `results.edn`. The public repo carries a manifest too, with the nine open source libraries of our list, so anyone can see a real run and copy an entry. An entry looks like this:

```clojure
{my-org/my-lib
 {:git/url "https://github.com/my-org/my-lib.git"
  :git/ref "v1.2.0"                                ; branch, tag, or sha
  :magic   {:build {:exclude [my.lib.jvm-only]}}}} ; optional: written as magic.edn if the repo ships none
```

## One command: `bb check-all`

`bb check-all` walks the manifest. For each library it clones the repo, writes the build config from the manifest if the repo ships none, then builds and tests it on both compilers:

- `nos build` and `nos test`, on MAGIC (`nos` is Nostrand, MAGIC's command-line tool)
- `cljr -X:test`, on ClojureCLR (`cljr` is its command-line tool)

`bb check <lib>` does a single library. Here is the end of a run on the public manifest:

```text
wrote results.edn (9 libs: 9 pass, 0 fail; MAGIC v0.14.0)

=== summary ===
  clojure/clr.data.generators        PASS
  clojure/clr.data.json              PASS
  clojure/clr.test.check             PASS
  flybot-sg/matcho                   PASS
  juji/editscript                    PASS
  org.clojure/math.combinatorics     PASS
  robertluo/fun-map                  PASS
  sg.flybot/lasagna-pattern          PASS
  sg.flybot/pullable                 PASS
```

Most runs are short, because the runner caches each result under a key of three values:

1. the commit the ref resolves to
2. the MAGIC version
3. a digest of the library's build and test config

`bb check-all` does one `git ls-remote` per library, with no clone, and reuses the recorded result when all three match. A new MAGIC version changes the key of every library, so the whole list runs again on the new compiler, and `bb check-all --force` ignores the cache.

```mermaid
flowchart TD
    L["libs.edn"] --> R["bb check-all"]
    R -->|per library| S{"ref + MAGIC version<br/>+ config unchanged?"}
    S -->|yes| K["reuse cached result"]
    S -->|no| B["clone, build and test again"]
    B --> W[("results.edn")]
    K --> W
```

A tag or a sha as the ref pins the library. A branch does not: when upstream moves, the next run tests the new code.

## Examples of what it found

Here is one bug of each kind: one in ClojureCLR, one in MAGIC.

**A ClojureCLR bug: `sort` was not stable.** The docstring of `sort-by` guarantees that equal elements keep their order. Sorting 17 items that all compare equal shows whether that holds:

```clojure
(mapv :i (sort-by :k (mapv (fn [i] {:i i :k 1}) (range 17))))

;; JVM and MAGIC: [0 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16]
;; ClojureCLR:    [0 14 13 12 11 10 9 15 8 6 5 4 3 2 1 7 16]
```

ClojureCLR sorted with .NET's `Array.Sort`, which is not a stable sort. No error shows, so code ported from the JVM just gives a different result. I fixed it in our fork ([#26](https://github.com/flybot-sg/clojure-clr/pull/26)), released in `1.11.0-flybot3`.

**A MAGIC bug: a `deftype` that implements a map interface.** [editscript](https://github.com/juji-io/editscript), a diff library for Clojure data, builds on the JVM and on ClojureCLR. On MAGIC before v0.13.0, `nos build` died on a type of this shape:

```clojure
(deftype Box [m]
  clojure.lang.IPersistentMap
  (count [_] (count m))
  (seq [_] (seq m)))

;; MAGIC: No match binding methodcount
```

`IPersistentMap` gets `count` from three interfaces, and MAGIC tried to bind the written method to one declaration instead of the slot that the three share. I fixed it in MAGIC ([#146](https://github.com/flybot-sg/magic/issues/146)), released in v0.13.0, and editscript now builds straight from upstream.

## What it does not cover

The list does not cover IL2CPP, Unity's ahead-of-time compiler, which an iOS build has to go through. Of course this concerns only MAGIC, but it is extremely relevant, to be sure it will work when we ship in Unity. A run builds and tests each library on Mono and .NET, not under IL2CPP. Only a real player build can tell me whether a library passes there, and that needs a machine with Unity installed. A separate [IL2CPP smoke project](https://github.com/flybot-sg/magic/tree/main/unity-examples/magic-unity-smoke) covers that gap. It does not build the libraries. It carries the smallest form of every IL2CPP bug we have hit, and I run it by hand after any fix that could behave differently under IL2CPP. [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler) describes it.

## Where it stands

As of MAGIC v0.14.0, in December 2026, the list has more than 30 libraries and they all pass. All but one build and pass their tests on both CLR compilers. That one ships no tests, so it only builds.

Of the nine open source ones, four build straight from upstream with no source change, only build config from the manifest: [clr.test.check](https://github.com/clojure/clr.test.check), [clr.data.json](https://github.com/clojure/clr.data.json), [clr.data.generators](https://github.com/clojure/clr.data.generators) and editscript from 0.8.0.

It is not every open source library recompiled, the way Rust does it with [Crater](https://rustc-dev-guide.rust-lang.org/tests/crater.html). It is the libraries we ship. But a compiler fix now has a real integration test suite behind it, one command away, and our client can see at each release that their libraries build and pass on both CLR compilers.