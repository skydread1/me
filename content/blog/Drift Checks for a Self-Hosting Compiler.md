---
tags:
  - clojure
  - dotnet
  - compiler
  - bootstrap
  - devops
  - magic
date: 2026-08-24
repos:
  - [magic, "https://github.com/flybot-sg/magic"]
rss-feeds:
  - all
  - clojure
---
## TLDR

[MAGIC](https://github.com/flybot-sg/magic) is a compiler that turns Clojure into .NET, and because it compiles itself, it commits its own compiled DLLs into the repo. Once I made the compilation deterministic, the drift check became a byte diff of those DLLs against a fresh rebuild. It also means `git status` shows exactly which DLLs a change affects.

## Why the compiler commits its own output

[MAGIC](https://github.com/flybot-sg/magic) is a compiler that turns Clojure source into `.dll` files (a `.dll` is the .NET unit of compiled code), so Clojure can run in Unity, even on iOS. [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler) has more info about the project.

Most projects rebuild their binaries on every build, so the binaries always match the source. A self-hosting compiler cannot start from nothing, because it is built by its own previous version. MAGIC **compiles itself**, and it commits that previous version to git: its `.clj.dll`s are committed, then reused to build the next version (the C# parts rebuild like any project). Rebuilding the compiler with itself and committing the result is called **bootstrapping**.

A committed DLL is a snapshot of everything that fed it at one moment in time. If one of those inputs changes and nobody rebuilds the DLL, the committed bytes no longer match what a fresh build would produce. That is **drift**, and it can go undetected.

## A drift that went through every check

For every change that needs new DLLs, I push a pair of commits: the source change, then the bootstrap with the DLLs it affects. `git log` shows the newest first, so each bootstrap sits above its fix:

```
8ae40888 chore(bootstrap): refresh typed-passes DLL for proxy-super shadowed-this fix
7b639c7b fix(compiler): resolve proxy-super base type from enclosing proxy
5da7deff chore(bootstrap): refresh analyze-host-forms DLL for inherited interface property fix
8c9a0d7e fix(compiler): resolve inherited interface properties via interface walk
```

The problem was the second commit of each pair. The compiler was not deterministic, so after a bootstrap every DLL had different bytes, whether the change affected it or not. I had to pick by hand the ones I thought were affected. That works for a fix in one compiler namespace, but it is a guess when the change is in the C# runtime, which every DLL depends on.

In [bc629a67](https://github.com/flybot-sg/magic/commit/bc629a6702001240352f2fd808736a198ca19290) I changed `hasheq`, the function the C# runtime uses to hash Clojure values, so that strings and maps hash as they do on JVM Clojure. What I did not consider is that a compiled `case` expression stores the hash of each key in a jump table inside the DLL. The change made every committed DLL that holds such a table stale, including standard library ones whose `.clj` source had not been touched. The code compiled and the tests passed. Weeks later, every `clojure.spec.alpha` regex op threw `No matching clause` ([#40](https://github.com/flybot-sg/magic/issues/40)), and [b70ac965](https://github.com/flybot-sg/magic/commit/b70ac965de8780dbbbdaf7d15ab2ab5d8c40bc5a) refreshed the 51 DLLs my selection had missed.

As I was explaining this to a colleague, he asked very casually: "why not make the compiler deterministic then?". That is how I decided to look into it.

## What I had before determinism

Before determinism, a byte diff was useless: every rebuild changed every DLL. I had two workarounds instead.

### Claude Code picked the DLLs to commit

Choosing which DLLs carried a real change was a judgment call, and I delegated it to Claude Code: given the source change, reason about which binaries it can reach, commit only those, and revert the rest.

No tool could catch a wrong pick, and the hash change above shows what a wrong pick costs. It is also bad engineering practice to rely on an LLM for a check that must be deterministic. In my opinion, **an LLM should help us write the deterministic tooling, not be the tooling.**

### A manifest of source fingerprints

The second workaround guarded against forgetting the rebuild entirely. A committed manifest maps each DLL to a **fingerprint** of its `.clj` source, a SHA-256 hash that changes whenever the file changes:

```clojure
clojure.core {:source "magic-compiler/src/stdlib/clojure/core.clj"
              :sha256 "33435bc12bcc893ebe91319b5cefa21aa6cfb31254b5269c4cc687feedebb1d2"}
```

The task that rebuilds the DLLs rewrites the manifest in the same run, and CI hashes every source again and compares. So CI fails when a source changed and nobody ran the rebuild. The manifest is still in the repo and still checked, but it is no longer the only guard.

### What neither workaround could see

Neither workaround looked at the committed bytes. The hash change went through both: no `.clj` source moved, so every fingerprint still matched. The diagram below shows the blind spot:

```mermaid
flowchart TD
    SRC["Source .clj"] --> BIN["Compiled DLL"]
    RT["C# runtime"] --> BIN
    SRC -->|hashed| FP["Manifest says: in sync"]
    RT -->|not watched| GAP["Blind spot:<br/>runtime changed, source did not"]
```

The only check that covers both inputs is a byte diff of the DLLs themselves, and that needs a deterministic compiler.

## Making the build deterministic

**Deterministic** here means one thing: the same sources and the same toolchain produce the same bytes, on any machine. I found the causes by compiling the same namespace twice, then on two different machines, and diffing the disassembled output. There were four:

| What changed the bytes | Why | The fix |
|---|---|---|
| Order of class members | Maps keyed by host objects iterate in a different order in each process | Sort by content before emitting |
| Source paths | Each `def` stored the absolute path of its file | Store the load-relative path |
| Generated names | Numbered by counters shared by the whole process | Reset the counters for each compiled file |
| Module ID and timestamp | `Reflection.Emit` writes a random GUID and the build time | Overwrite both once the file is saved |

With the four fixes, the bytes depend on the source and the toolchain, and on nothing else. A Linux container running mono 6.12 rebuilds every committed compiler and standard library DLL byte for byte from a tree committed on macOS with mono 6.14.

The rest of this section explains each cause, and [docs/deterministic-compilation.md](https://github.com/flybot-sg/magic/blob/main/docs/deterministic-compilation.md) has the full inventory.

### Class member order

Take one small form:

```clojure
(reify
  System.IDisposable (Dispose [_] ...)
  Object             (ToString [_] ...))
```

Compiled twice in a row, it used to emit its two methods in two different orders:

```text
run 1:                            run 2:
.method public Dispose  ...       .method public ToString ...
.method public ToString ...       .method public Dispose  ...
```

Both DLLs hold the same two methods, but member order decides where each body lands in the file, so one swapped pair moves every byte after it.

The compiler collects those methods in a map keyed by `MethodInfo` objects. A `MethodInfo` is a host object with no value to hash, so the CLR hashes it by identity, with a number it assigns per process, and the map iterates in a different order in every process. Maps keyed by `Type` or `Var` objects have the same problem, and five places in the compiler iterated collections that way. Each now sorts its entries by a key built from the content, which for a method is its full signature string.

Those sorts compare strings by raw UTF-16 code units (`String.CompareOrdinal`). The CLR's default string comparison follows the culture rules of the machine, so the same sort could come out in a different order on another machine.

### Source paths

Every `def` stores the `:file` path of its source in metadata, and it used to be the absolute path, so the bytes depended on where the repo was cloned. It is now the load-relative path, `clojure/zip.clj` instead of `/home/me/.../clojure/zip.clj`, as on JVM Clojure. Some committed DLLs still carried `/home/nasser/...` paths, from builds made years ago by Ramsey Nasser, who wrote MAGIC.

### Generated names

Every anonymous fn compiles to a generated type, and those types were numbered by counters shared by the whole process (the gensym counter is one of them). Everything `nos` (Nostrand, the command-line tool that runs MAGIC) does before it compiles your file consumes those counters: booting compiles Nostrand's own Clojure in memory, and resolving dependencies runs more. So any edit to that early code shifted every number in every file compiled after it.

For example, adding one anonymous fn to `nostrand/core.clj` renumbered every committed standard library DLL, and the only difference in each was `__49` becoming `__50`. The counters now reset at each compile that writes a file, so an emitted name depends only on the namespace and the toolchain. The diagram below shows before and after:

```mermaid
flowchart TD
    subgraph after["after"]
        direction TB
        a1["one fn added early"] --> a2["every file starts numbering<br/>from the same reset value"]
        a2 --> a3["only DLLs whose own<br/>source changed differ"]
    end
    subgraph before["before"]
        direction TB
        b1["one fn added early"] --> b2["the shared counter is one<br/>ahead from there on"]
        b2 --> b3["every DLL compiled after it<br/>changes: __49 becomes __50"]
    end
```

The reset has a price, which Ramsey pointed out when I described it to him. A counter shared by the whole process guarantees that a gensym name is unique in that process, and a reset per file lets two files produce the same name. It only matters when one namespace is split across several files and a macro `def`s a var with a gensym name. Nothing in MAGIC or its standard library does that, and [#141](https://github.com/flybot-sg/magic/issues/141) tracks the fix.

### Module ID and timestamp

Two values in the emitted file say nothing about the code: the build timestamp, and the **MVID**, a GUID that identifies the module and is random on every run. `Reflection.Emit` has no option to control either, where the C# compiler has `-deterministic`, so MAGIC patches the bytes once the assembly is saved.

A file cannot contain the hash of itself, so the order matters. MAGIC first writes zero into both fields, then hashes the whole file with SHA-256 and writes that hash into the MVID slot.

## What the check does today

All of it runs from a single command, `bb check-drift`, in GitHub CI on every change, right after a fresh build. It regenerates every committed output (the DLLs, and the C# files MAGIC generates from templates), then runs `git status` on those paths. If a tracked file changed, something was not refreshed, and the build fails with the list of what drifted:

```text
Drift detected: a generated file or committed DLL is stale.
The working tree now holds the refreshed version of each path below.
Commit them if the drift is expected (chore(bootstrap): refresh ...);
investigate before reverting if not.

 M nostrand/references/clojure.spec.alpha.clj.dll
```

Two runtime DLLs are the exception. The C# build stamps the commit SHA into them, so their bytes change with every commit by design, and the check restores them from the commit instead.

The check has one limit: it can only compare what the build regenerates. When the byte diff went live, seven standard library DLLs were in the repo that no build task ever rebuilt, the oldest from 2020, and one of them came from a source file that could no longer compile ([#45](https://github.com/flybot-sg/magic/issues/45)). The diff could not flag them, because nothing rewrote them. I found them through the old absolute paths still inside them, and the normal flow now rebuilds all seven.

## The payoff

We can see exactly which DLLs a source change affects, whether it came from the Clojure compiler or the C# runtime: after a bootstrap, `git status` lists them.

The drift check in CI is a byte diff, and it catches a missing bootstrap for every DLL the build regenerates.

The diff is also a review tool. Only the DLLs a change really affects move, so an unexpected DLL in the list is a signal. I often ask Claude Code to diff the DLLs after a change and tell me if anything looks suspicious or unexpected.

And we get usable versioning on the DLLs themselves: `git log` on one of them lists only the commits that really changed it. So when a DLL misbehaves, the last commit that touched it, and the source commit paired with it, point to the cause.