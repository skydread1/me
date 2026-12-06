---
tags:
  - clojure
  - dotnet
  - clr
  - unity
  - magic
date: 2026-12-05
repos:
  - [magic, "https://github.com/flybot-sg/magic"]
  - [clojure-clr, "https://github.com/flybot-sg/clojure-clr"]
rss-feeds:
  - all
  - clojure
---
## TLDR

Since v0.14.0, [MAGIC](https://github.com/flybot-sg/magic) reloads a saved Clojure file in the running Unity Editor. For years our setup was: develop with ClojureCLR, ship with MAGIC. It is now: develop with MAGIC, ship with MAGIC. This article explains how we got there, and how the reload works.

## One edit cost a full build

[MAGIC](https://github.com/flybot-sg/magic) compiles Clojure to .NET DLLs at build time, with its command line `nos`. Unity loads those DLLs as plugins. [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler) explains why the compiler runs at build time.

From the end of 2022, the Unity package only loaded compiled DLLs. So the Editor had no compiler. To see one edit, a developer ran a full `nos build`, and Unity then reloaded all its assemblies. That is a slow loop for a language made for interactive development.

## Why the Editor and the player differ

The Editor and a player do not have the same limits.

The Editor runs on Mono, which has a JIT. So a compiler can run inside the Editor, and generate IL while the game runs.

A player for iOS, Android or a console is built with IL2CPP. It cannot generate code, so all its IL must exist at build time. That is the job of MAGIC.

So hot reload was always possible in the Editor. But MAGIC was not stable enough yet, so the compiler fixes came first.

## 2023: ClojureCLR in the Editor

In March 2023, [Hong](https://github.com/hongheng), an engineer on the Unity team of our client [Golden Island](https://www.80166.com/), put [ClojureCLR](https://github.com/clojure/clojure-clr) in the Editor. ClojureCLR compiles a source file when the program loads it, so a saved file can reload. Players kept MAGIC.

So the setup became: develop with ClojureCLR, ship with MAGIC.

It gave the team a fast loop again. It also had a cost.

### Two compilers must agree

One game now ran on two compilers. The code that a developer tested in the Editor was not the code that shipped.

A bug in one compiler could then break one side only. Golden Island's team removed a workaround for `clojure.datafy` from a library, and the Editor broke. I had fixed a wrong method call in MAGIC, and ClojureCLR had the same bug.

That kept happening. So we forked ClojureCLR 1.11 and fixed what differed. For example, the [fork](https://github.com/flybot-sg/clojure-clr) makes `sort` and `compare` order values as MAGIC does, and makes a string hash to the same value as on the JVM.

### Three tries to package it

I wanted one Unity package that gives this setup to any project. It took three tries.

1. The package moved MAGIC's DLLs out of the Editor when it found ClojureCLR in the project. It worked, but Unity logged one line per DLL on every reload.
2. A second package variant marked the MAGIC DLLs for players only.
3. One package ships both runtimes. A scripting define symbol, `MAGIC_RUNTIME_IN_EDITOR`, decides which one the Editor loads. My colleague [Parth](https://github.com/parth-io) built it, on Hong's idea.

The table below shows what the third version loads.

|                      | MAGIC    | ClojureCLR |
| -------------------- | -------- | ---------- |
| Editor, symbol unset | excluded | included   |
| Editor, symbol set   | included | excluded   |
| Player               | included | excluded   |

## 2026: MAGIC in the Editor

Two compilers meant two sets of bugs to fix. The real answer was to remove ClojureCLR from the Editor, and to let MAGIC reload the code there: develop with MAGIC, and ship with MAGIC.

MAGIC had a starting point. Its compiler runs on Mono and can compile a form in memory: that is how `nos` runs tests and its REPL. But that compiler had never run inside the Unity package, and the way from there to a working reload was long.

Parth did that work for v0.14.0. He had to change four parts of MAGIC:

- **The runtime.** It now reaches the compiler through one entry point, and it boots the same way in `nos` and in both Editors.
- **Loading from source.** `load-file` and `load-string` now work. A load compiles a file into one assembly, and an error reports its file and line, as on JVM Clojure.
- **`nos`.** It has a second build, `nos build :dev`, for code that must stay redefinable. Its dependency resolver also runs in the Editor, so the Editor finds a project's sources like `nos` does.
- **The Unity package.** It ships the MAGIC compiler, for the Editor only. One bootstrap task writes the compiler for `nos` and for the package, so the two copies come from the same build.

### What a save does

The diagram below shows the two builds of one source, and the path of a saved file.

```mermaid
flowchart LR
    src["Clojure source"]
    src -->|"nos build"| prod["Assets/Plugins/Magic<br/>production DLLs"]
    prod --> player["players"]
    src -->|"nos build :dev"| dev["dev DLLs,<br/>outside Assets"]
    dev -->|"loaded at boot"| editor["MAGIC Editor"]
    src -->|"save a file"| mem["compiled in memory"]
    mem --> editor
```

There are two builds because they use different compiler flags.

- `nos build` is the production build. A function call goes straight to its target, which is fast. But a caller compiled that way does not see a function that was defined again later.
- `nos build :dev` is the development build. Each call goes through the var, so a caller sees the new definition.

At boot, a MAGIC Editor loads the dev DLLs. If a source file is newer than its DLL, the Editor compiles that file from source.

When you save a file, the package's `ClojureReloader` sees the change. It waits until the file has settled. Then MAGIC compiles the file in memory, into one assembly, and the running game uses the new definitions. Unity does not restart.

### How a project turns it on

1. Set the Editor runtime to MAGIC in `Project Settings > MAGIC`.
2. Add a `:dev` output folder to `magic.edn`, and run `nos build :dev` once.
3. Build a `ClojureReloader` over `Clojure.SourceRoots`, and call its `Poll` method from the main loop.

The third step is in the project's own C#, because only the project knows its main loop. The [Unity integration guide](https://github.com/flybot-sg/magic/blob/main/docs/unity-integration.md) and the [package README](https://github.com/flybot-sg/magic/blob/main/magic-unity/README.md) give the details.

## What it does not do yet

- **No order between files.** Files saved together reload in no fixed order. If a file loads before its dependency, it fails, and you save it again.
- **A macro, protocol or type change needs a dev build.** The dev DLLs of the namespaces that use it still hold the old version. Run `nos build :dev` again.
- **Memory grows.** Each reload adds one assembly, and Mono does not unload it before Unity reloads its assemblies.
- **No REPL.** A MAGIC Editor starts no socket REPL. [Arcadia](https://github.com/arcadia-unity/Arcadia) had one, with ClojureCLR.

## What comes next

ClojureCLR is still in the package, and the Editor loads it when the setting is off. Once Golden Island's team confirms hot reload on MAGIC, the package will ship MAGIC alone. Then one compiler builds everything, and we have one set of bugs to fix.