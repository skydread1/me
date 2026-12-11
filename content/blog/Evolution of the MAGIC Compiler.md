---
tags:
  - clojure
  - clr
  - dotnet
  - unity
  - compiler
  - magic
date: 2026-12-04
repos:
  - [magic, "https://github.com/flybot-sg/magic"]
  - [magic-conformance, "https://github.com/flybot-sg/magic-conformance"]
  - [ci-clj-clr, "https://github.com/flybot-sg/ci-clj-clr"]
  - [clojure-clr, "https://github.com/flybot-sg/clojure-clr"]
  - [rct-clr, "https://github.com/flybot-sg/rct-clr"]
rss-feeds:
  - all
  - clojure
aliases:
  - Making Magic stable
  - MAGIC Compiler and Nostrand Integration
  - Porting a Clojure Library to the CLR
---
## TLDR

MAGIC compiles Clojure to .NET at build time, so Clojure can run in Unity games on iOS, Android and consoles, where Unity's IL2CPP backend cannot run code generated at runtime. This article follows MAGIC from Ramsey Nasser's first version in 2015, through my work on it at Flybot from 2020, to 2026, when I took over its maintenance. Since v0.14.0, the Unity Editor and the players run code compiled by MAGIC.

## MAGIC genesis

Clojure is a **hosted language** on the JVM, meaning it compiles to JVM bytecode and runs on the JVM like any Java program, and therefore benefits from the Java ecosystem. Clojure came out in 2007. Soon enough, some people wanted to run Clojure on other hosts like the CLR, the runtime of .NET.

There is an official Clojure-to-CLR compiler called [ClojureCLR](https://github.com/clojure/clojure-clr) by [David Miller](https://github.com/dmiller), made public in 2009. It works the same way, but this time the Clojure program is compiled to IL (bytecode that .NET runs) and runs like any other C# program on the CLR. It follows the releases of JVM Clojure closely and it is still active today.

Just to clarify, "runtime" is used to mean different things, and it confused me:
- The CLR is a *virtual machine* that runs .NET code.
- ClojureCLR's runtime is a *library*: the C# code that every compiled Clojure program calls, like the collections and the vars.
- "at runtime" means *while the program runs*, as opposed to at build time.

In 2014, [Tims Gardner](https://github.com/timsgardner) and [Ramsey Nasser](https://nas.sr/about/) started [Arcadia](https://github.com/arcadia-unity/Arcadia). It runs ClojureCLR inside the [Unity](https://unity.com/) Editor. Its goal was live coding: you change Clojure while the game runs in the Editor. Unity uses a fork of the open-source [Mono](https://www.mono-project.com/) .NET runtime in its Editor, and ships it inside PC games.

This worked well in the Editor and to ship to PC (and Android until 2019). However, it could not work to ship to iOS and consoles. Indeed, Apple does not want applications to generate code at runtime for security reasons. Same goes for the consoles. So the code must go through the [IL2CPP](https://docs.unity3d.com/Manual/IL2CPP.html) compiler which is an IL to C++ converter. And IL2CPP does not have JIT like Mono does so it cannot load IL that would have been generated at runtime.

This has two consequences. First, nothing can make the code faster while the game runs. For C#, this costs little, because the C++ compiler already optimises everything at build time. A dynamic language like Clojure loses more: its dynamic calls are usually made fast at runtime, by generating code for the types each call receives. Second, the code must never generate code at runtime. More precisely, if your code does that, IL2CPP does not complain but the call throws on the device. Unfortunately ClojureCLR does exactly this with the [DLR](https://learn.microsoft.com/en-us/dotnet/framework/reflection-and-codedom/dynamic-language-runtime-overview) (Dynamic Language Runtime).

So for Arcadia the flow was this:

```mermaid
flowchart LR
    clj["mylib.clj"] -->|"ClojureCLR<br/>compiles"| il["IL,<br/>with DLR call sites"]
    il --> editor["Unity Editor"]
    il --> pc["PC game"]
    il --> ios["iOS or console game,<br/>through IL2CPP"]
    editor --> jit["Mono's JIT makes machine code,<br/>also from the IL that the DLR<br/>writes at runtime ✅"]
    pc --> jit
    ios --> ko["the build succeeds,<br/>the DLR call sites<br/>throw on the device ❌"]
```

We could think that we could just have ClojureCLR compile in AOT mode, like we would do on the JVM? But no, we cannot do this because ClojureCLR's AOT mode only saves the IL of each namespace in a DLL, and that IL still relies heavily on the DLR at **runtime**.

Therefore, Ramsey Nasser decided to create his own Clojure-to-CLR compiler, [MAGIC](https://github.com/flybot-sg/magic), written in Clojure, that does not emit code at runtime to comply with IL2CPP and that offers more control over the DLLs emitted because, to quote [his README](https://github.com/flybot-sg/magic/blob/main/magic-compiler/README.md#rationale-and-history) from 2015: "the byte code the standard compiler generates is not as good as it can be in situations where the JVM and CLR semantics do not match up, namely value types and generics. MAGIC was built primarily to support better control over byte code, and a well reasoned approach to Arcadia export."

The diagram below shows how a Clojure file reaches a phone or a console with MAGIC:

```mermaid
flowchart LR
    subgraph build["Build machine"]
        clj["mylib.clj"] -->|"MAGIC<br/>compiles"| dll["mylib.clj.dll<br/>IL"]
        dll -->|"Unity's IL2CPP<br/>transpiles"| cpp["C++ source"]
        cpp -->|"Xcode's Clang"| ios["iOS app"]
        cpp -->|"Android NDK's Clang"| droid["Android app"]
        cpp -->|"the console SDK's<br/>C++ compiler"| con["console game"]
    end
    subgraph device["Device"]
        cpu["the CPU runs machine code<br/>made from mylib.clj:<br/>no IL, no JIT"]
    end
    ios -->|"ships"| cpu
    droid -->|"ships"| cpu
    con -->|"ships"| cpu
```

So to recap. ClojureCLR can run well in the Editor but it cannot by design ship to mobile and consoles. At [Flybot](https://www.flybot.sg), our client runs their card and board game platform on all platforms so we saw MAGIC as the solution for us to use Clojure in both our JVM backend and Unity (CLR) frontend.

One more thing is that doing hot reloading via ClojureCLR in the Editor was possible but not with MAGIC. As of 2026, MAGIC can be used for hot reloading in the Editor!

Following is the timeline, for a nice visual of what was achieved throughout the years.

```mermaid
timeline
    title From Clojure to one compiler in Unity
    2007 : Clojure, on the JVM
    2009 : ClojureCLR, on the CLR
    2014 : Arcadia, Clojure inside the Unity Editor
    2015 : MAGIC, the compiler moves to the build
    2020 : MAGIC compiles itself : Flybot starts to port its game libraries to MAGIC
    2022 : Typed calls and inline caches : Hashes that agree on every runtime : The compiler leaves the Unity package
    2023 : ClojureCLR in the Editor : The game builds and runs on Mono and IL2CPP
    2026 : One repository and one release : v0.14.0, MAGIC in the Editor and in the player
```

## 2015: initial design of MAGIC

Ramsey made three design decisions at the start.

First, the IL is plain Clojure data. For Arcadia, Ramsey used to hack ClojureCLR's C# compiler directly, and he found it "slow, error prone, and dangerous". So he wrote mage, a library where each IL instruction is a Clojure map, what Ramsey calls **symbolic IL**. The `bb pipeline` output in the 2026 section later shows the symbolic IL of `(+ 1 2)`. Since the IL is only data, the compiler builds it with pure functions, and we can inspect it at the REPL or transform it like any other Clojure data. Only one function, `emit!`, has side effects: it reduces over the data and calls `Reflection.Emit` once per instruction, and MAGIC then saves the result as a DLL. So MAGIC also uses `Reflection.Emit`, but at build time only. This confused me at first, but `Reflection.Emit` is fine as long as it is at build time. So isolating the side effect at the very edge while having a pure Clojure representation of the IL to be generated is a very good plus for debugging and reasoning about the compiler.

Second, the compiler is written in Clojure, on top of [`tools.analyzer`](https://github.com/clojure/tools.analyzer). `tools.analyzer` is a Clojure open-source library that turns Clojure code into an AST. Its advantage is that it is host-agnostic, so MAGIC adds the CLR-specific code on top, such as type inference. Then MAGIC turns each AST node into the symbolic IL mentioned above.

Third, the runtime is ClojureCLR's. Ramsey forked it to save time. The collections, the vars and the reader are David Miller's code.

At first, MAGIC did not compile itself: ClojureCLR's compiler compiled MAGIC's own sources. More on that in 2020. Arcadia never switched to MAGIC. So for years, MAGIC was a compiler that worked but that no game shipped with.

## 2020: MAGIC compiles itself

In 2020, Ramsey removed everything that generates code from the ClojureCLR runtime he had forked. That means he removed ClojureCLR's C# compiler and the DLR library. What is left is the data side of Clojure: the collections, the vars, and the reader that turns text into that data.

Ramsey moved the DLR job into a dedicated repo `magic-runtime`. It has no code generation: it looks the method up by reflection, at every call.

Reflection itself works under IL2CPP, even at runtime, because it only reads types that the build already produced. IL2CPP only fails on `Reflection.Emit`, the .NET API that writes new IL at runtime. The DLR uses both, and `magic-runtime` uses only the first one.

The diagram below shows the runtime in 2020. `nos` is MAGIC's CLI, from the `nostrand` repo.

```mermaid
flowchart LR
    clr["ClojureCLR<br/>runtime + C# compiler"]
    gone["the C# compiler,<br/>Reflector, the DLR:<br/>they generate IL at runtime"]

    subgraph cr["clojure-runtime"]
        keep["collections, reader,<br/>vars"]
        seam["added: the slot where<br/>MAGIC's compiler plugs in"]
    end

    subgraph mr["magic-runtime"]
        hand["dispatch by reflection,<br/>written by hand"]
    end

    subgraph run["The runtime"]
        cljdll["Clojure.dll"]
        magdll["Magic.Runtime.dll"]
    end

    clr -->|"kept ✔️"| keep
    clr -->|"dropped ❌"| gone
    keep --> cljdll
    seam --> cljdll
    hand --> magdll

    ship["loaded by nos at startup,<br/>and by Unity"]

    cljdll --> ship
    magdll --> ship
```

Before 2020, ClojureCLR's compiler compiled MAGIC's sources at every start. In October 2020, `nos` moved to the compiler-free runtime, so MAGIC had to compile itself: it became **self-hosted**.

So the previous version of the MAGIC compiler is committed in the repo as DLLs, the **seed**, and it compiles the next version. This is called **bootstrapping**. The diagram below shows the compilation before and after MAGIC was bootstrapped:

```mermaid
flowchart LR
    src["MAGIC's source<br/>in Clojure"]

    subgraph before["until Oct 2020"]
        clr["ClojureCLR's compiler<br/>in C#35;"]
        c1(["compile"])
        mem["MAGIC, in memory<br/>rebuilt at every start"]
        clr --> c1 --> mem
    end

    subgraph after["since Oct 2020"]
        seed["the seed:<br/>the previous MAGIC,<br/>committed as DLLs"]
        c2(["compile"])
        next["the next MAGIC,<br/>as DLLs"]
        seed --> c2 --> next
        next -->|"committed as<br/>the new seed"| seed
    end

    src --> c1
    src --> c2
    mem ==>|"compiled the<br/>first seed"| seed
```

## 2020: a real user

I joined Flybot in 2020, and [Robert Luo](https://github.com/robertluo) told me about MAGIC.

Our client is [Golden Island](https://www.80166.com/), a card game and board game platform.

The games' backend logic is in Clojure and runs on JVM servers. The frontend is done in Unity C#. Instead of having duplicated logic in both Clojure and C#, we wanted to be able to reuse our backend Clojure APIs in Unity. Hence our interest in MAGIC.

I contacted Ramsey to get MAGIC working for our client in late 2020. He took the time to walk me through the compiler and its tooling with a lot of patience and I am grateful for that. As I was reporting the bugs or issues I was facing while trying to compile my libs, Ramsey was taking the time to address them.

## 2021: our first successful compilation!

Between February and March 2021, our card game library compiled with MAGIC and its tests passed. It needed a few workarounds in its Clojure code, for example `:cljr` reader conditionals for `deftype` equality.

Two months later, our first small library compiled with IL2CPP! So our first MAGIC-compiled library could run on iOS. That was a huge milestone already. A few months later, in November, a game and its dependencies were able to compile with MAGIC and run on Android. However, Chinese card games have many possible combinations, and listing all of them was too slow on MAGIC, especially for the opening move where the combinations are high.

## 2022: collaborations with Ramsey

These results were promising and exciting, so Flybot collaborated with Ramsey. The first collaboration, in early 2022, was about performance. The second one, at the end of 2022, was about bugs.

The first optimisation was static function calls. For each function, the compiler can emit an extra static method, `invokeStatic`, with typed parameters. When the compiler knows which function a call targets, it calls `invokeStatic` directly, and skips the var lookup and the boxing of the arguments. It is for production builds only though: if you redefine a function in the REPL, the callers skip the var lookup, so they never see your new definition.

When `invokeStatic` cannot be used, the compiler can still skip the boxing. A function compiled by MAGIC also implements a typed interface with an `invokeTyped` method. When the compiler knows the function's type, it casts the var's value to that interface and calls `invokeTyped` with typed arguments. This one still works in the REPL, as long as the new definition keeps the same types.

For instance, take this function:

```clojure
(defn add [^long a ^long b] (+ a b))
```

The diagram below shows the three methods MAGIC emits for `add`, and which call uses which one.

```mermaid
flowchart LR
    a["(add 1 2)<br/>add cannot change"]
    b["(add 1 2)<br/>add can be redefined"]
    c["(map add xs ys)<br/>add is just a value"]
    v1["the var #'add"]
    v2["the var #'add"]
    subgraph cls["add's class"]
        s["invokeStatic(long, long)"]
        t["invokeTyped(long, long)"]
        i["invoke(Object, Object)"]
    end
    a --->|"skips the var,<br/>no boxing"| s
    b -->|"reads the var"| v1
    v1 -->|"typed arguments,<br/>no boxing"| t
    c -->|"reads the var"| v2
    v2 -->|"boxed arguments"| i
```

The second optimisation was [polymorphic inline caching](https://en.wikipedia.org/wiki/Inline_caching#Polymorphic_inline_caching). An interop call such as `(.Play x)` cannot know the type of `x` at compile time. The first call with a new type finds the method by reflection, and stores it at that call site. The next calls with the same type skip the reflection. *Polymorphic* means that one call site remembers several types: if `x` is sometimes a `Card` and sometimes a `Board`, the call site keeps the method for each. The DLR does the same, but it generates IL for each cached call. In `magic-runtime`, the cache holds a delegate to the method that already exists, so nothing is generated at runtime. Only the call site classes are generated, as C# source from [Mustache](https://mustache.github.io/) templates, before the runtime is built.

A JIT or the DLR watches the program run: once they see that `x` is always a `Card`, they write new code that calls `Card.Play` directly. MAGIC cannot write code while the game runs, so everything has to be prepared at build time. Polymorphic inline caching without code generation was one idea of Ramsey that paid off: on his test project, interop calls on instances got about 30 times faster than with plain reflection.

Some bugs were fixed too. For instance, [Hong](https://github.com/hongheng), an engineer on Golden Island's Unity team, saw our game throw "Not a valid card" in Unity, while the same code worked with `nos`. In Unity, `(:id card)` returned nil for every card. A record looks up its fields with a `case` on keywords, and `case` computes the keyword hashes at compile time. Those hashes came from .NET's `GetHashCode`, which is not guaranteed to be the same across runtimes! So the hashes computed by `nos` at compile time did not match the ones Unity computed at runtime. Ramsey moved `case` to Murmur3, a hash that is the same on every runtime. And in 2026, I moved the record hashes to Murmur3 too, and made the string hashes match JVM Clojure's.

At the end of 2022, we had a full game running in Unity on Mono properly, but we were facing issues with the IL2CPP build.

## 2022: one build pipeline

Magic.Unity used to have a compilation window and a runtime. You could list the Clojure namespaces you wanted to compile from a Clojure project in a window in the Unity Editor. However, there was a mismatch between the MAGIC DLLs of `nos` and those of Magic.Unity. Also the compilation window was not easy to use and we wanted to use `nos` directly.

I suggested to Ramsey that we stop trying to maintain both the compilation window and the `nos` compilation, and remove the window completely. That allowed us to focus on fixing compiler issues instead of focusing on tooling in the Editor that was not really used by the client anyway. Hot reload in the Editor would come later, once the compiler was stable.

So, in November 2022, the compilation was removed and Magic.Unity became only a runtime that can use the latest MAGIC DLLs. So the Editor had no compiler. To see one edit, a developer ran a full `nos build`, and Unity then reloaded all its assemblies. That was the trade-off of removing the Editor compilation window.

## 2023: ClojureCLR in the Editor

In March 2023, Hong put ClojureCLR in the Editor of the Unity project for the game platform because he wanted to have the hot reloading feature. ClojureCLR compiles a source file when the program loads it, so a saved file can reload. He knew it was possible to use ClojureCLR in the Editor with success because that is what Arcadia did back then. Of course he still shipped with MAGIC because the goal was to ship to all platforms.

So the setup became: develop with ClojureCLR, ship with MAGIC.

It gave the team a fast loop. But one game now ran on two compilers, and the code that a developer tested in the Editor was not the code that shipped. So we had to ensure the same behaviour between MAGIC and ClojureCLR, and often it was not the case. Also, an important thing to remember is that MAGIC only ported Clojure up to 1.10 (not even fully at the time), while Hong was using ClojureCLR 1.11 (an older version today, but the latest one when he added ClojureCLR in the Editor). Hence the MAGIC 1.10 and ClojureCLR 1.11 mismatch you will see all along the article. In practice, it was not a big deal since their code base was rarely using 1.11 features.

## 2023: IL2CPP, at last

Ramsey told me that it is difficult to write IL that IL2CPP does not reject, because IL2CPP is proprietary and keeps changing, so it is more or less a guessing game. At some point he found the pattern that was preventing us from compiling. And for the first time, in July 2023, we were able to run a game end to end in Unity on both Mono and IL2CPP!

From September 2023 onwards, Golden Island shipped some of its games on MAGIC in production, through 2024 and 2025, how cool!

## 2026: making MAGIC stable

In 2026, I was done with some projects at work and wanted to revisit MAGIC, now that I knew I could use an LLM to help me understand the code base and find and fix bugs faster. Then I decided to carry on its development because there was still a lot to achieve, and Ramsey, who did not have time to maintain the compiler, was happy about it.

The compiler worked for the most part, but three things around it needed work:

- MAGIC lived in six repositories, each with its own version and no shared release.
- The internals had no documentation, and there was no public development workflow.
- Golden Island's team actually carried workarounds for MAGIC, in its Clojure libraries, but also in its Unity project to have MAGIC compile properly etc.

So I set two goals. I wanted a compiler stable enough to delete every workaround in the gaming platform's Clojure libraries, and a Unity integration clean enough to delete the ones in its Unity project.

First thing I did was to consolidate MAGIC's six repositories into one monorepo under our [Flybot](https://github.com/flybot-sg) org. I then improved the tooling around the compiler, which helped me fix bugs faster, and improved the integration in Unity, which was the whole point of the compiler in the first place.

### Monorepo

The six repositories always worked as one system. So a **monorepo** was the obvious choice, with one version and one CI for all of them. I used [git-filter-repo](https://github.com/newren/git-filter-repo) to merge the six trees. It kept every author and every commit date. The history goes back to 2009, because the runtime is a fork of ClojureCLR and carries [David Miller](https://github.com/dmiller)'s commits. So every commit of Ramsey, David Miller and the other contributors is still there.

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

With one repository, the internals also got their [docs](https://github.com/flybot-sg/magic/tree/main/docs), from why MAGIC exists to how to port a library, and a [CONTRIBUTING](https://github.com/flybot-sg/magic/blob/main/CONTRIBUTING.md) guide for the development workflow.

### Tools before fixes

I am not a compiler expert, and I did not try to become one first. My plan was to make the compiler show what it does. `bb pipeline` takes one form and prints it at each stage: the macroexpansion, the AST with its types, and the symbolic IL. This is the output for `(+ 1 2)`. I shortened the nested AST nodes to `...`:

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

`bb prepl-eval` runs the same form on a live MAGIC runtime and returns the result as data. With these two tasks I can see what the compiler emits and what the code does. That is most of what I need to locate a bug, and it helps an LLM in the same way.

So a debug flow could be to first run `bb pipeline` and see if there is any problem with how the symbolic IL looks, and if that does not help, to use `bb prepl-eval` and infer issues from it.

### Deterministic compilation

The repository commits the compiled DLLs alongside their sources. A fix is then two things, the source change and the impacted DLLs. I always separate it into 2 commits, one for the source fix and one for the DLLs, so it is clear if the bootstrapping step was missed.

But in a hypothetical scenario where I forget the DLLs, the two no longer match, and nothing fails at that time. That is **drift**. At first, every rebuild changed every DLL, so CI could not tell a real change from noise. So I made the compilation **deterministic**. The same sources now give the same bytes on every machine, and CI compares the committed DLLs byte for byte. See [Drift Checks for a Self-Hosting Compiler](https://www.loicb.dev/blog/drift-checks-for-a-self-hosting-compiler) for more details.

### IL2CPP special test suite

Some code runs on Mono and fails only after IL2CPP. As Ramsey said, finding out why is often a guessing game. So I built a [standalone Unity project](https://github.com/flybot-sg/magic/tree/main/unity-examples/magic-unity-smoke) that holds a minimal case for each IL2CPP bug we have hit. I run it on every new PR to ensure IL2CPP does not break. All the bugs we encountered with Ramsey on IL2CPP were added to the test suite as well.

### Bugs and Clojure 1.10 parity

I started on the bugs once the monorepo, the tools, the CI and the IL2CPP test project were in place. Some had been open on Ramsey's repositories for years. One result made me happy. David Miller's [clr.test.check](https://github.com/clojure/clr.test.check) compiled on MAGIC with no source tweaks. Before, I had to comment out its `clojure.core` require and rewrite every `core/let`, only to avoid a MAGIC bug.

But it was a sort of false positive. At that time, a compile could fail without an error: the compiler read any reader exception as the end of the file, and wrote a truncated DLL! That bug was fixed [later](https://github.com/flybot-sg/magic/issues/104).

Then our own libraries showed that some workarounds were still needed. The simple reason was that MAGIC's port of Clojure 1.10 was not complete. So I completed it before anything newer. It was easy to detect what was missing: I just had to check all the workarounds made by the client over the years for the missing 1.10 functions.

### ClojureCLR's conventions

MAGIC's CLI tool, `nos`, expected a `project.edn` to compile and run a Clojure project. Why not a `deps.edn` from [tools.deps](https://github.com/clojure/tools.deps) like most libraries today? Well because MAGIC is older than tools.deps! So Ramsey made his own project deps and test runner conventions at the time. The Clojure libs also needed a hand-written `dotnet.clj` to build and test. So in June 2026, I made `nos` read `deps.edn` instead. That was a big step, because a Clojure developer now describes a CLR library with the same file as on the JVM. I was making `nos` read a `:clr` alias in `deps.edn`, which maps each JVM lib to its CLR lib when the port is in another repo.

However, I noticed afterwards that David Miller's [`cljr`](https://github.com/clojure/clr.core.cli) reads a `deps-clr.edn` file. So I made `nos` read the same file, and the docs now recommend it over the `:clr` alias. Now a library ported for ClojureCLR builds with `nos` as it is, as long as it stays within Clojure 1.10. It was important to match David Miller's convention. It lets me run his ported libraries right away, with no extra config file. And porting a library for MAGIC now also ports it for ClojureCLR, so we contribute to the Clojure CLR ecosystem.

But there is one ClojureCLR convention that `nos` cannot match: the test runner. `cljr -X:test` activates the `:test` alias of `deps-clr.edn`, and that alias names the test runner to call, David Miller's [port](https://github.com/dmiller/test-runner) of Cognitect's [test-runner](https://github.com/cognitect-labs/test-runner). MAGIC cannot load that test runner. It needs `clr.tools.namespace` and `clr.tools.reader`, and the reader calls `clojure.lang.Reflector`, a class that MAGIC's runtime does not have, because MAGIC resolves its calls at compile time. But `nos test` does not need a runner anyway since the way it works is that it finds the test namespaces in the source paths, and runs them with `clojure.test` directly. So when a library needs test options they go in a small `magic.edn` file.

`magic.edn` also tells `nos build` where to write the DLLs, and that matters in a Unity project. Unity gives every file an ID, a GUID, and a scene points to a file through that ID. Before each build, `nos build` deletes its output folder and writes all the DLLs again. So Unity sees new files, with new GUIDs. That is fine for the compiled Clojure. But some libraries also ship a C# DLL, already compiled, and `nos build` copies it too. A scene that uses that C# DLL would lose it at every build. So `magic.edn` can put these C# DLLs in a folder of their own, which `nos build` never deletes.

```clojure
;; magic.edn
{:build {:namespaces [my.game.core]             ; the namespaces to compile
         :out        "Assets/Plugins/Magic"     ; compiled Clojure, deleted and written again at each build
         :csharp-out "Assets/Plugins/CSharp"}}  ; the C# DLLs the libraries ship, never deleted
```

The diagram below shows which tool reads which file, and where `nos build` writes.

```mermaid
flowchart LR
    deps["deps-clr.edn<br/>paths, deps, aliases"]
    me["magic.edn<br/>options for nos"]
    deps --> cljr["cljr -X:test"]
    cljr --> runner["the test-runner"]
    deps --> test["nos test"]
    me --> test
    test --> ct["clojure.test,<br/>no test runner"]
    deps --> build["nos build"]
    me --> build
    build -->|":out, wiped<br/>at each build"| clj["Assets/Plugins/Magic<br/>compiled Clojure"]
    build -->|":csharp-out,<br/>never wiped"| cs["Assets/Plugins/CSharp<br/>C# DLLs the libraries ship"]
```

### Two compilers in one Unity package

A bug in ClojureCLR could break the Editor while MAGIC was correct. A wrong method call in `clojure.datafy` showed it: I had fixed it in MAGIC, and ClojureCLR had the same bug. So with my colleague [Parth](https://github.com/parth-io), we set up our [fork](https://github.com/flybot-sg/clojure-clr) of ClojureCLR 1.11, and we fixed such bugs on both sides. We had no choice because the client was using ClojureCLR in the Unity Editor.

I wanted one clean package that ships both our fork of ClojureCLR and the latest MAGIC, so the client runs both compilers with our latest fixes. It took me two tries, and then Parth built the final one on Hong's idea: one package ships both runtimes, so the dev can use ClojureCLR in the Editor for their hot reloading and ship with MAGIC.

### Integration tests on real libraries

One thing I added also was to automate testing MAGIC and also ClojureCLR on the 30+ libs the gaming platform was relying on. Also, there are not that many public libs ported to the CLR, so I made the effort to port our open-source libs when possible, as well as some of [Robert](https://github.com/robertluo)'s. So I created 2 repos on our Flybot org. The first one is [ci-clj-clr](https://github.com/flybot-sg/ci-clj-clr), which is the image we run internally on our Clojure libs, hence it has [Babashka](https://github.com/babashka/babashka) inside for convenience. But it also bundles JVM Clojure, the latest version of MAGIC and our [fork](https://github.com/flybot-sg/clojure-clr) of ClojureCLR. Details in [Magic Compiler tested Against 33 Real Libraries](https://www.loicb.dev/blog/magic-compiler-tested-against-33-real-libraries). The second one is [magic-conformance](https://github.com/flybot-sg/magic-conformance), a runner that clones each library of a list, builds it, and runs its tests on both CLR compilers.

Now, to prove to myself and by extension to the client that MAGIC was now stable, I created an internal project that runs both compilers using magic-conformance on all the deps of the games, 30+ libs. This highlighted a few errors remaining in the compiler, and as the MAGIC releases went, more and more libraries were green on my sweep, until September 2026 (MAGIC v0.13.0), when all the libs built and passed their tests on both compilers successfully. Big milestone here! Details in [Magic Compiler tested against real libraries](https://www.loicb.dev/blog/magic-compiler-tested-against-33-real-libraries).

One small note on the [Rich Comment Tests](https://github.com/matthewdowney/rich-comment-tests): they only run on the JVM, so [rct-clr](https://github.com/flybot-sg/rct-clr) extracts them on the JVM into a plain `.cljc` test file the CLR runs. Nine of our libs use it. Details in [Rich Comment Tests on the CLR](https://www.loicb.dev/blog/rich-comment-tests-on-the-clr). We actually use [Robert's fork](https://github.com/robertluo/rich-comment-tests) of RCT, with an opinionated change detailed in the article. Before, the expected value was evaluated, but when the evaluation threw, it was compared as written:

```clojure
(list :a)   ;=> (:a)   ; passed: (:a) throws, so it is compared as the list (:a)
(list :a 1) ;=> (:a 1) ; failed: (:a 1) is a keyword lookup that returns nil
```

Now `;=>` always evaluates, and a quote is how you ask for a literal value:

```clojure
(list :a)   ;=> '(:a)
(list :a 1) ;=> '(:a 1)
```

I think it is a better design, since an expectation now reads like the same assertion written by hand in a `deftest`.

Finally, porting so many libs is a bit time consuming, so I created Claude Code skills to port libs so that they work on both MAGIC and ClojureCLR, and to remove the existing workarounds for the limitations of previous MAGIC versions etc. It really sped up the process. They are only available internally, but maybe I'll add the plugins to our public org since they can help anyone port libs to the CLR and help create the `magic.edn` for instance.

Anyway, now on each MAGIC release, I have my IL2CPP test suite to ensure IL2CPP does not break, and the 30+ libs to run on both compilers to ensure nothing broke as well.

### Hot reload on MAGIC

Now that the compiler was stable, we could finally do what we planned in 2022. Since v0.14.0 the Unity Editor runs MAGIC, and when you save a Clojure file, the Editor reloads it while the game runs. 

For years our setup was: develop with ClojureCLR, ship with MAGIC. It is now: develop with MAGIC, ship with MAGIC. 

So the code you reload in the Editor is compiled by the same compiler that ships the game to PC, mobile and consoles. Arcadia had the same loop in 2014, but it could not ship to iOS or consoles. [Hot Reload for Clojure in Unity](https://www.loicb.dev/blog/hot-reload-for-clojure-in-unity) explains how it works.

The diagram below shows how a Clojure source reaches the Editor and the players since v0.14.0.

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

Parth showed interest in MAGIC early on. After the single package, he built the reloader. I was then busy on another project, so he also took over the hot reload on MAGIC.

Golden Island's libraries now build on MAGIC with no workaround. In their Unity project, our package replaced their own copy of Magic.Unity and their own reloader. And a second person contributes to the compiler. Very exciting times.

### What comes next

The next release, 0.15.0, is a clean-up release. First, I am thinking of having MAGIC run jank's [clojure-test-suite](https://github.com/jank-lang/clojure-test-suite). MAGIC's own test suite compares MAGIC's compiled code with MAGIC's own `eval`, so it is not enough. It only ensures that nothing from the previous version breaks. jank's suite checks the standard library against JVM Clojure, function by function.

Then we will fix the remaining known bugs.

Finally, once our client confirms that hot reload on MAGIC works well for them, we will remove ClojureCLR from the Unity package and retire our fork of ClojureCLR.

Only then will 0.16.0 port Clojure 1.11, since MAGIC's standard library is still Clojure 1.10. After that, maybe, `nos` moves from Mono to [CoreCLR](https://github.com/dotnet/runtime), because Unity is moving to CoreCLR too.

## Credits

MAGIC would not be where it is today without these people:

- [David Miller](https://github.com/dmiller), for ClojureCLR, which he has maintained since 2009. MAGIC's runtime is a fork of his, and `nos` now follows his conventions.
- [Ramsey Nasser](https://nas.sr/about/), for creating MAGIC, and for walking me through it with a lot of patience since 2020.
- [Tims Gardner](https://github.com/timsgardner), who started Arcadia with Ramsey.
- [Robert Luo](https://github.com/robertluo), who told me about MAGIC in 2020, and whose libraries and fork of RCT we use.
- [Hong](https://github.com/hongheng), for the bug reports from Golden Island's Unity team, ClojureCLR in the Editor, and the idea of one package with both runtimes.
- [Parth](https://github.com/parth-io), who built that package and the hot reload on MAGIC, and is now the second contributor to the compiler.