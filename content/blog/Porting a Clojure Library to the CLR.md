---
tags:
  - clojure
  - dotnet
  - clr
  - devops
  - magic
date: 2026-12-05
repos:
  - [magic, "https://github.com/flybot-sg/magic"]
  - [fun-map, "https://github.com/robertluo/fun-map"]
  - [lasagna-pattern, "https://github.com/flybot-sg/lasagna-pattern"]
  - [rct-clr, "https://github.com/flybot-sg/rct-clr"]
rss-feeds:
  - all
  - clojure
---
## TLDR

Two compilers run Clojure on .NET. [ClojureCLR](https://github.com/clojure/clojure-clr) follows the latest Clojure. [MAGIC](https://github.com/flybot-sg/magic) supports Clojure 1.10 but it is the one that can ship a Unity game. This article shows how one port of a library can now easily work on both.

## Two compilers on the CLR

"Porting a library to the CLR" can mean two things, because the CLR has two Clojure compilers.

|                                  | ClojureCLR                 | MAGIC                        |
| -------------------------------- | -------------------------- | ---------------------------- |
| Clojure version                  | follows the latest Clojure | 1.10                         |
| Can ship a Unity game (IL2CPP)   | no                         | yes                          |
| Command line                     | `cljr`                     | `nos`                        |
| Dependency file                  | `deps-clr.edn`             | `deps-clr.edn`               |
| Test setup                       | a `:test` alias            | `magic.edn`, optional        |

[ClojureCLR](https://github.com/clojure/clojure-clr) is [David Miller](https://github.com/dmiller)'s port, and it is the reference Clojure on .NET. Public libraries are usually ported for it. [MAGIC](https://github.com/flybot-sg/magic) is the compiler we maintain at [Flybot](https://flybot.sg). It exists for one case: Clojure inside a Unity game, where ClojureCLR cannot go (see [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler)).

So my advice depends on where the library must run:

- **A general .NET library:** port it for ClojureCLR, and test it with [`cljr`](https://github.com/clojure/clr.core.cli), its command line.
- **A library that must run in a Unity game:** it must also build on MAGIC. Then it must stay within Clojure 1.10.

The rest of this article is the port itself. Each section says which compiler it concerns.

## Both compilers: one `deps-clr.edn`

A JVM `deps.edn` is not enough on the CLR, and the reason is Maven. Most JVM libraries come as Maven artifacts, and neither `cljr` nor `nos` can fetch them. A CLR dependency is a git or a local dependency.

So the ClojureCLR community uses a second file, `deps-clr.edn`. `cljr` reads it in place of `deps.edn`, and the JVM tools never read it. This is [fun-map](https://github.com/robertluo/fun-map)'s:

```clojure
;; deps-clr.edn
{:paths ["src"]
 :aliases
 {:test {:extra-paths ["test"]
         :extra-deps  {io.github.dmiller/test-runner
                       {:git/tag "v0.5.3clr"
                        :git/sha "ae91dd2727bbf70eb3a6d869a19953de3819dfbc"}}
         :exec-fn     cognitect.test-runner.api/test
         :exec-args   {:dirs ["test"]}}}}
```

MAGIC did not read that file before 2026. A MAGIC library carried a `project.edn` for its dependencies and a hand-written `dotnet.clj` for its build. So a library ported for one compiler did not build on the other.

I changed MAGIC to follow ClojureCLR's convention: `nos` now reads `deps-clr.edn`, and resolves it like `cljr` does. The diagram below shows the files of a ported library today, and who reads each one.

```mermaid
flowchart LR
    deps["deps.edn"] --> clj["clojure<br/>(JVM)"]
    clr["deps-clr.edn"] --> cljr["cljr<br/>(ClojureCLR)"]
    clr --> nos["nos<br/>(MAGIC)"]
    medn["magic.edn<br/>(optional)"] --> nos
```

The file has one cost. A dependency shared by the JVM and the CLR has its version in two files, and you must update both.

## Tests: one command per compiler

The two compilers do not run tests the same way.

**On ClojureCLR**, `cljr -X:test` runs David Miller's port of the Cognitect [test-runner](https://github.com/dmiller/test-runner). The `:test` alias above declares it.

**On MAGIC**, `nos test` cannot load that runner. One of its dependencies reads record literals through ClojureCLR's `Reflector` class, and MAGIC's runtime has no `Reflector`. So `nos test` finds the test namespaces itself and runs `clojure.test` directly. It reads an optional `magic.edn`, where a project states only what differs from the defaults:

```clojure
;; magic.edn
{:test {:aliases [:test]}}
```

Both commands run the same test files:

```bash
cljr -X:test   # ClojureCLR
nos test       # MAGIC
```

## Both compilers: Rich Comment Tests

Many of our libraries test with [rich comment tests](https://github.com/robertluo/rich-comment-tests). That runner is JVM-only. [rct-clr](https://github.com/flybot-sg/rct-clr) reads the rich comments on the JVM and writes a plain `clojure.test` file. ClojureCLR and MAGIC can both run that file. [Rich Comment Tests on the CLR](https://www.loicb.dev/blog/rich-comment-tests-on-the-clr) explains the design.

## A library with C# code

Some libraries ship a C# class next to their Clojure. Two things differ from the JVM.

**On both compilers**, the CLR has no classpath for types. `:import` only finds a type in an assembly that the process has already loaded. So the library needs a small loader namespace that loads its DLL first.

**On MAGIC**, the DLL must also reach the Unity project that uses the library. People used to copy it by hand in a build script. `nos build` now copies each dependency's C# assembly into the build output. [docs/native-assemblies](https://github.com/flybot-sg/magic/blob/main/docs/native-assemblies.md) covers both points.

## MAGIC only: the Clojure 1.10 limit

ClojureCLR has the functions of recent Clojure versions. MAGIC stops at Clojure 1.10. A function added in 1.11, such as `update-vals` or `parse-long`, does not exist on MAGIC.

A library can define a missing function itself, under a `:cljr` reader conditional. The 1.11 keyword-argument calling convention has no such fix. So a library that must build on MAGIC keeps to 1.10 idioms in its shared code.

## The libraries we ported

### fun-map

[fun-map](https://github.com/robertluo/fun-map) is Robert Luo's library. I ported it to the CLR. Its sources are `.cljc` files with `:clj`, `:cljs` and `:cljr` branches, so one repository serves every platform.

It is ported the ClojureCLR way. It carries the `deps-clr.edn` above and no MAGIC file, and its CI installs ClojureCLR and runs `cljr -X:test`. It also builds on MAGIC with no change. That is what the shared `deps-clr.edn` is for.

### lasagna-pattern

[lasagna-pattern](https://github.com/flybot-sg/lasagna-pattern) is a monorepo. Two of its components, `pattern` and `collection`, run on ClojureCLR. Each one has its own `deps-clr.edn`.

Its tests are rich comment tests. A Babashka task generates the test file with rct-clr, then runs `cljr -X:test` in each component. One limit shows there: Malli has no CLR port, so the tests that need Malli stay JVM-only.

## Going further

The full guide is in the MAGIC repository: [porting a library](https://github.com/flybot-sg/magic/blob/main/docs/porting-libraries-to-magic.md), [CLR dependency files](https://github.com/flybot-sg/magic/blob/main/docs/clr-dependency-files.md) and [cross-platform Clojure](https://github.com/flybot-sg/magic/blob/main/docs/writing-cross-platform-clojure.md). To test one library on the JVM and on both CLR compilers in CI, see [Testing a Clojure Library on Three Compilers](https://www.loicb.dev/blog/testing-a-clojure-library-on-three-compilers).