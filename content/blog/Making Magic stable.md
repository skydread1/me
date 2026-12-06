---
tags:
  - clojure
  - dotnet
  - clr
  - unity
  - compiler
  - devops
  - magic
date: 2026-09-09
repos:
  - [magic, "https://github.com/flybot-sg/magic"]
  - [magic-conformance, "https://github.com/flybot-sg/magic-conformance"]
  - [ci-clj-clr, "https://github.com/flybot-sg/ci-clj-clr"]
  - [clojure-clr, "https://github.com/flybot-sg/clojure-clr"]
  - [rct-clr, "https://github.com/flybot-sg/rct-clr"]
rss-feeds:
  - all
  - clojure
---
## TLDR

In 2026 I took over [MAGIC](https://github.com/flybot-sg/magic), the compiler that runs our Clojure inside Unity, and I am not a compiler expert. This article gives the decisions that made it stable: one repository, tools before fixes, checks that a machine does, and tests on real libraries. On that stable compiler, v0.14.0 brought hot reload to the Unity Editor, so we now develop and ship with one compiler.

## Why I took over a compiler in 2026

[MAGIC](https://github.com/flybot-sg/magic) (Morgan And Grand Iron Clojure) compiles Clojure to .NET at build time, so Clojure can run in a Unity game, including on iOS. [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler) tells its history, and why [ClojureCLR](https://github.com/clojure/clojure-clr) cannot do that job.

At [Flybot](https://flybot.sg), our client [Golden Island](https://www.80166.com/) ships its games on MAGIC. The same Clojure libraries run on the JVM server and in the Unity client. MAGIC's creator is [Ramsey Nasser](https://nas.sr/about/). I worked with him on it from 2020 to 2023 (see [MAGIC Compiler and Nostrand Integration](https://www.loicb.dev/blog/magic-compiler-and-nostrand-integration)): he wrote the compiler fixes that our games needed, and he took the time to explain the compiler to me, with a lot of patience. I am grateful to him for that. By 2026 he no longer had time to maintain it. In February 2026 I told him that I wanted to take it over. He agreed with my idea of a monorepo, and he still answers my questions.

The compiler worked for the most part, but three things around it needed work:

- MAGIC lived in six repositories, each with its own version and no shared release.
- The internals had no documentation, and there was no public development workflow.
- Golden Island's team carried workarounds for MAGIC, in its Clojure libraries and in its Unity project.

I had left MAGIC aside after 2023. In 2026 I came back to it, because I could now work with an LLM and be more efficient. Claude Code can explain a codebase that I do not know, and it is very good at finding bugs.

So I set two goals. The first was a compiler stable enough to delete every workaround in the Clojure libraries of the gaming platform. The second was a Unity integration clean enough to delete the workarounds in the Unity project itself. This article gives the decisions that got me there.

## 1. One repository, not six

The six repositories always worked as one system. So a **monorepo** was the obvious choice: one version, one place to file a bug, and one CI. A single pull request can now carry a compiler change, the runtime change that it needs, and a standard library fix.

The diagram below shows the merge.

```mermaid
flowchart LR
    m1["magic"] --> gfr
    m2["mage"] --> gfr
    cr["Clojure.Runtime"] --> gfr
    mr["Magic.Runtime"] --> gfr
    no["nostrand"] --> gfr
    mu["Magic.Unity"] --> gfr
    gfr{{"git-filter-repo<br/>(full history kept)"}} --> mono["flybot-sg/magic<br/>one repo, one version, one CI"]
```

I used [git-filter-repo](https://github.com/newren/git-filter-repo) to merge the six trees. It kept every author and every commit date. The history goes back to 2009, because the runtime is a fork of ClojureCLR and carries [David Miller](https://github.com/dmiller)'s commits. So the history itself credits Ramsey Nasser, David Miller, and everyone who contributed.

One history also helps to find the commit that introduced a bug. A person or an LLM can bisect across the compiler, the runtime and the Unity package at once.

## 2. Tools before fixes

I am not a compiler expert, and I did not try to become one first. My plan was to make the compiler show what it does. Every tool is a [Babashka](https://babashka.org/) task (see [Clojure Monorepo with Babashka](https://www.loicb.dev/blog/clojure-monorepo-with-babashka)).

### `bb pipeline`

`bb pipeline` takes one form and prints it at each stage: the macroexpansion, the AST with its types, and the IL. This is the output for `(+ 1 2)`. I shortened the nested AST nodes to `...`:

```bash
$ bb pipeline '(+ 1 2)'

================================================================
FORM   (+ 1 2)
================================================================

================================================================
MACROEXPAND
================================================================
(. clojure.lang.Numbers (add 1 2))

================================================================
AST (skeleton)
================================================================
{:args ...
 :method #object[System.Reflection.RuntimeMethodInfo 0x6ab6fcd0 "Int64 add(Int64, Int64)"],
 :original ...
 :type System.Int64,
 :op :intrinsic,
 :il-fn #object[<magic>magic_intrinsics$add-mul-compiler__0 ...],
 :form (. clojure.lang.Numbers (add 1 2)),
 :target ...}

================================================================
TYPES (4 typed nodes)
================================================================
  :intrinsic (. clojure.lang.Numbers (add 1 2)) :: System.Int64
  :const 1 :: System.Int64
  :const 2 :: System.Int64
  :const clojure.lang.Numbers :: :class

================================================================
SYMBOLIC IL (3 instructions)
================================================================
  ldc.i8 1
  ldc.i8 2
  add.ovf
```

We can see in this example that the AST node has `:op :intrinsic`. An **intrinsic** is a call that the compiler can emit directly, and `Numbers.add` is one. So the IL has no var lookup and no function call: the whole form becomes three CLR instructions.

### `bb prepl-eval`

`bb pipeline` shows what the compiler emits, but it does not run the form. `bb prepl-eval` runs it on a live MAGIC runtime and returns the result as data:

```clojure
$ bb prepl-eval '(+ 1 2)'

{:tag :ret, :val "3", :ns "user", :ms 2.1492, :form "(+ 1 2)"}
```

With these two tasks I can see what the compiler emits and what the code does. That is most of what I need to locate a bug. It helps an LLM in the same way: with them, Claude Code finds the origin of a bug much faster than by reading the compiler's source.

The other tasks are in [docs/development](https://github.com/flybot-sg/magic/blob/main/docs/development.md).

## 3. A machine checks the committed DLLs

MAGIC is **bootstrapped**: the previous version of the compiler compiles the next one. So the repository commits the compiled DLLs next to their sources. A fix is then two things, the source change and the DLLs that carry it. If I forget the DLLs, the two no longer match, and nothing fails at that time. That is **drift**.

At first, every rebuild changed every DLL. So I asked Claude Code to pick the DLLs that a change really touched. It was good at it, but I had no guarantee it would not pick wrongly. In my opinion, an LLM should help us write the deterministic tooling, not be the tooling.

So I made the compilation **deterministic**. The same sources now give the same bytes on every machine, and CI compares the committed DLLs byte for byte. [Drift Checks for a Self-Hosting Compiler](https://www.loicb.dev/blog/drift-checks-for-a-self-hosting-compiler) has the details and the cost.

## 4. A Unity project for IL2CPP bugs

Some code runs on Mono and fails only after IL2CPP, Unity's ahead-of-time backend. Ramsey had warned me that IL2CPP's documentation is incomplete, so a lot must be found by tests.

I did not want to find those failures again inside our large game projects. So I built a [standalone Unity project](https://github.com/flybot-sg/magic/tree/main/unity-examples/magic-unity-smoke) that holds a minimal case for each IL2CPP bug we have hit. When a fix can behave differently under IL2CPP, its case goes into that project.

It does not run in CI, because an IL2CPP build needs a machine with Unity. I run it by hand.

## 5. Foundation first, then the backlog

Only with the monorepo, the tools, the CI and the IL2CPP project in place did I start on the bugs. Some had been open on Ramsey's repositories for years. Each fix commit names the issue that it closes, with the original `nasser/*` numbers. Then I fixed more in the compiler: invalid IL, a wrong cast on a protocol hint, integer overflow.

One result made me happy. David Miller's [clr.test.check](https://github.com/clojure/clr.test.check) compiled on MAGIC with no source patch. Before, I had to comment out its `clojure.core` require and rewrite every `core/let`, only to avoid a MAGIC bug.

But "it compiles" proved less than I thought. At that time, a compile could fail without an error: the compiler read any reader exception as the end of the file, and wrote a truncated DLL! That bug was fixed [later](https://github.com/flybot-sg/magic/issues/104). It is one more reason to test on real libraries, as in section 7.

Then our own libraries showed that some workarounds were still needed. The reason was that MAGIC's port of Clojure 1.10 was not complete. So I completed it before anything newer, and I put every compiler option in one namespace, `magic.flags`.

A release is now one command. `bb tag` creates the tag, and a CI job builds and publishes the release. Each release is in the [CHANGELOG](https://github.com/flybot-sg/magic/blob/main/CHANGELOG.md).

## 6. ClojureCLR's conventions for dependencies

MAGIC is older than `deps.edn`. Its task runner, `nos`, read its own `project.edn`. A library also needed a hand-written `dotnet.clj` to build and test.

My first answer was my own convention: `nos` read `deps.edn`, with a `:clr` alias for the CLR libraries. It worked, but it was not what the ClojureCLR community writes. David Miller's [`cljr`](https://github.com/clojure/clr.core.cli) reads a `deps-clr.edn` file. So I made `nos` read the same file.

Now a library ported for ClojureCLR builds with `nos` as it is, as long as it stays within Clojure 1.10. [fun-map](https://github.com/robertluo/fun-map) is the proof: its CI tests it with `cljr`, and it builds on MAGIC with no change. [Porting a Clojure Library to the CLR](https://www.loicb.dev/blog/porting-a-clojure-library-to-the-clr) gives tips on how to port a lib to the CLR.

## 7. Every release tested on real libraries

My goal was to compile every library that Golden Island's platform depends on, with no fork and no workaround. So each release must pass on all of them.

- **The runner is open source.** [magic-conformance](https://github.com/flybot-sg/magic-conformance) clones each library of a list, builds it, and runs its tests on both CLR compilers. See [Magic Compiler tested Against 33 Real Libraries](https://www.loicb.dev/blog/magic-compiler-tested-against-33-real-libraries).
- **Three compilers in CI.** Our [ci-clj-clr](https://github.com/flybot-sg/ci-clj-clr) image holds JVM Clojure, MAGIC and ClojureCLR. When the two CLR compilers disagree, the JVM result decides. See [Testing a Clojure Library on Three Compilers](https://www.loicb.dev/blog/testing-a-clojure-library-on-three-compilers).
- **Rich comment tests.** Most of our recent libraries use them, and they could not run on the CLR. That became [rct-clr](https://www.loicb.dev/blog/rich-comment-tests-on-the-clr).

Then I removed the workarounds myself, in Golden Island's libraries. For each one I reproduced the bug first, and I checked that the new compiler fixed its cause. I wanted to show that none of them was needed anymore.

## 8. Two compilers in one Unity package

In 2022 the compiler left the Unity package, so the Editor had no compiler and one edit cost a full build. My plan was to fix the compiler first, and to add hot reload once it was stable. In 2023 [Hong](https://github.com/hongheng), an engineer on Golden Island's Unity team, put ClojureCLR in the Editor to see an edit without a build. [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler) tells that part.

So the setup became: develop with ClojureCLR, ship with MAGIC. A bug in ClojureCLR could then break the Editor while MAGIC was correct. A wrong method call in `clojure.datafy` showed it: I had fixed it in MAGIC, and ClojureCLR had the same bug. So my colleague [Parth](https://github.com/parth-io) set up our [fork](https://github.com/flybot-sg/clojure-clr) of ClojureCLR 1.11, and we fixed such bugs on both sides.

I wanted one clean package that reproduces that setup. It took me two tries, and then Parth built the final one on Hong's idea: one package ships both runtimes, and one setting picks the Editor's.

## 9. Hot reload on MAGIC, and one compiler again

With a stable compiler, the plan of 2022 could finish. **Since v0.14.0 the Unity Editor runs MAGIC, and a saved Clojure file reloads in the running Editor, with no rebuild and no restart.**

This is the feature that the 2022 decision had put on hold, and it does more than save time. For years our setup was: develop with ClojureCLR, ship with MAGIC. It is now: develop with MAGIC, ship with MAGIC. The code that a developer reloads in the Editor comes from the compiler that builds the game. So a compiler bug is found once and fixed once.

[Hot Reload for Clojure in Unity](https://www.loicb.dev/blog/hot-reload-for-clojure-in-unity) explains how it works.

## 10. A second contributor

Parth showed interest in MAGIC, and he built the single package and then the reloader. After that I was busy on another project, so he also took the hot reload on MAGIC.

MAGIC is open source, and it is open to new contributors.

## Where the LLM helped, and where it misled

It helped in four places:

- It explained compiler code that I did not know.
- It found bugs fast, once it had `bb pipeline` and `bb prepl-eval`.
- It read decompiled DLLs well.
- It can bisect one history that covers every component.

It misled in two places:

- **The DLL picks** of section 3. A check that must be deterministic cannot be a judgment.
- **The docs.** I asked an LLM to write them, and the result was bad. I wrote almost all of them again by hand. The LLM now fixes typos and draws the diagrams.

I also wrote Claude Code skills that port a library to the CLR and remove obsolete workarounds (see [Building Claude Code Plugins for the Team](https://www.loicb.dev/blog/building-claude-code-plugins-for-the-team)). They mostly point at the [docs](https://github.com/flybot-sg/magic/tree/main/docs) of the repository, so the docs stay the source of truth.

## The result

A change to MAGIC now passes through the checks below before a release.

```mermaid
flowchart LR
    change["a change"] --> look["bb pipeline<br/>bb prepl-eval"]
    look --> tests["compiler tests<br/>in CI"]
    tests --> drift["byte comparison of<br/>the committed DLLs"]
    drift --> libs["real libraries on<br/>three compilers"]
    libs --> il2cpp["IL2CPP project,<br/>by hand"]
    il2cpp --> rel["release"]
```

Golden Island's libraries now build on MAGIC with no workaround. The Unity Editor hot-reloads Clojure on MAGIC, so a team develops and ships with one compiler. And a second person contributes to the compiler.

## Going forward

Hot reload on MAGIC decides the next step. Once our client confirms that it works well for them, we remove ClojureCLR from the package, and with it the fork that we maintain. We also like jank's [test suite](https://github.com/jank-lang/clojure-test-suite) for `clojure.core`, and we might add it to check the compiler's behaviour even more. Then MAGIC can move past Clojure 1.10: the port of Clojure 1.11 comes next. Finally, maybe, `nos` moves from Mono to CoreCLR.