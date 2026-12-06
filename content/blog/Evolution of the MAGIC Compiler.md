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
rss-feeds:
  - all
  - clojure
---
## TLDR

MAGIC compiles Clojure to .NET at build time. It exists because iOS and Unity's IL2CPP forbid code generation at run time. This is its story, from 2015 to the first game that built for both Mono and IL2CPP in 2023, with a short look at what came after.

## The timeline

[MAGIC](https://github.com/flybot-sg/magic) compiles Clojure to .NET, so Clojure can run inside a Unity game, even on iOS. I have led the MAGIC work at [Flybot](https://flybot.sg) since 2020. This article tells how it got there, in order. The timeline below is the map, and each section is one of its steps. It covers the years before 2026, and [Making Magic stable](https://www.loicb.dev/blog/making-magic-stable) tells what I did after.

```mermaid
timeline
    title From Clojure to one compiler in Unity
    2007 : Clojure, on the JVM
    2009 : ClojureCLR, on the CLR
    2014 : Arcadia, Clojure inside the Unity Editor
    2015 : MAGIC, the compiler moves to the build
    2020 : Flybot starts to build its games with MAGIC
    2022 : Typed calls and inline caches : Hashes that agree on every runtime : The compiler leaves the Unity package
    2023 : ClojureCLR in the Editor : The game builds and runs on Mono and IL2CPP
    2026 : One repository and one release : v0.14.0, MAGIC in the Editor and in the player
```

## 2007 to 2009: Clojure to CLR

Clojure is a **hosted language**: it does not have its own runtime. It compiles to the bytecode of an existing platform, and it uses that platform's runtime and libraries. Its first host was the JVM in 2007 and it is still the most used today by far. Game engines like [Unity](https://unity.com) use another host: the CLR, the runtime of .NET.

The Clojure compiler is not part of Java. It is a Java library, `clojure.jar`, and every Clojure program ships with it. By default, it compiles each source file to JVM bytecode when the program loads that file. The JVM then runs the bytecode.

In 2009, [David Miller](https://github.com/dmiller) started [ClojureCLR](https://github.com/clojure/clojure-clr) to host Clojure on the CLR. It works the same way: the compiler ships with the program, inside `Clojure.dll`, and it compiles the source at load. Its output is **IL**, the bytecode of .NET.

### The DLR

Clojure can call the methods of its host: Java methods on the JVM, .NET methods on the CLR. This is **interop**. To compile an interop call, the compiler needs the types of the object and of the arguments. Sometimes it does not have them.

ClojureCLR then leaves the choice to Microsoft's [DLR](https://learn.microsoft.com/en-us/dotnet/framework/reflection-and-codedom/dynamic-language-runtime-overview) (Dynamic Language Runtime). When that call site runs, the DLR generates IL for the types it sees. It keeps that IL for the next call with the same types.

So a ClojureCLR program generates code while it runs, at load and at those call sites. On a desktop or a server, nothing forbids that. However, some platforms forbid it, such as iOS, and Unity games ship there.

## 2014: Arcadia, Clojure inside Unity

In 2014, [Tims Gardner](https://github.com/timsgardner) and [Ramsey Nasser](https://nas.sr/about/) started [Arcadia](https://github.com/arcadia-unity/Arcadia). It runs ClojureCLR inside the Unity Editor. Its goal was live coding: you change Clojure while the game runs in the Editor.

The limit was the export, and the reason is how Unity runs IL. Unity has two **scripting backends**, and each build target uses one of them.

- **Mono** ships the IL. A **JIT** (just-in-time) compiler turns it into machine code on the device, while the game runs. The Editor runs on Mono.
- **[IL2CPP](https://docs.unity3d.com/Manual/IL2CPP.html)** translates all the IL to C++ at build time, and a C++ compiler makes the player. It can only translate IL that exists at build time.

The diagram below follows one ClojureCLR program through both backends.

```mermaid
flowchart LR
    clj["Clojure source"] -->|"ClojureCLR<br/>compiles"| il["IL"]

    il -->|"Mono backend:<br/>ship the IL"| jit["the JIT makes<br/>machine code<br/>on the device"]
    jit -->|"an interop call site<br/>asks for new IL"| ok["the DLR generates it,<br/>the JIT compiles it ✅"]

    il -->|"IL2CPP backend:<br/>translate at build time"| cpp["C++ source"]
    cpp -->|"C++ compiler"| nat["native player"]
    nat -->|"the program needs<br/>to generate IL"| ko["IL2CPP cannot<br/>generate IL ❌"]
```

A desktop player can use either backend. iOS and console players can only use IL2CPP. iOS marks each memory page as writable or executable, never both. So an app cannot generate code and then run it, and consoles have the same rule.

So Arcadia could not reach those players. Its own wiki says that it cannot export to "platforms that require IL2CPP compilation": iOS, WebGL and PlayStation 4 at the time.

Since 2019, Android ends up in the same place, although it has no such rule. Google Play requires a 64-bit build. Unity's Mono backend has no 64-bit ARM build, so the game must go through IL2CPP.

## 2015: Ramsey moves the compiler to the build

Ramsey's answer was a second compiler: MAGIC (Morgan And Grand Iron Clojure). It compiles every namespace on the build machine and saves each one as a DLL. The device gets no compiler. So all the IL exists at build time, which is what IL2CPP needs. Ramsey also wanted better control over the IL where JVM and CLR semantics differ, such as value types and generics.

MAGIC rests on three initial design decisions:

- **mage** makes IL plain Clojure data. `(il/ldstr "hi")` returns a map, and one function writes the bytes at the end. Its first commit is from May 2015.
- The compiler is written in Clojure, on top of [`tools.analyzer`](https://github.com/clojure/tools.analyzer). Its first commit is from July 2015.
- The runtime is ClojureCLR's. Ramsey forked it to save time. The collections, the vars and the reader are David Miller's code.

The fork still held ClojureCLR's compiler, and until 2020 MAGIC ran on it: ClojureCLR compiled MAGIC's sources at every start. In autumn 2020, Ramsey cut out the parts that generate code, and MAGIC has compiled itself since then (see [Drift Checks for a Self-Hosting Compiler](https://www.loicb.dev/blog/drift-checks-for-a-self-hosting-compiler)). A second library, `magic-runtime`, now does the DLR's job with no code generation. The diagram below shows the runtime as it is today.

```mermaid
flowchart LR
    clr["ClojureCLR<br/>runtime + C# compiler"]
    gone["the C# compiler,<br/>Reflector, the DLR:<br/>they generate IL at run time"]

    subgraph cr["clojure-runtime"]
        keep["collections, reader,<br/>vars"]
        seam["added: the slot where<br/>MAGIC's compiler plugs in"]
    end

    subgraph mr["magic-runtime"]
        hand["written by hand:<br/>the dispatch code"]
        gen["generated from templates:<br/>one cache type<br/>per call shape"]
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
    gen --> magdll

    ship["loaded by nos at startup,<br/>and by Unity in players<br/>and in a MAGIC Editor"]

    cljdll --> ship
    magdll --> ship
```

Arcadia never moved to MAGIC. Its last release is from April 2020.

## 2020 to 2023: a real user

I joined [Flybot](https://flybot.sg) in 2020, and [Robert Luo](https://github.com/robertluo) told me about MAGIC.

Our client is [Golden Island](https://www.80166.com/), a mobile card game and board game platform. Its game backend is a set of Clojure libraries that run on a JVM server. Its frontend is in Unity C#. We wanted the same libraries in the Unity client, not a second copy in C#, hence our interest in the MAGIC compiler. Write the game APIs once, and use them in both the JVM Clojure servers and the Unity frontend!

Robert asked me to contact Ramsey and to get MAGIC working for our games. I did it in October 2020, and I have led MAGIC integration on our side since then. Ramsey wrote the compiler fixes. I set the priorities with him, ran the calls, and tested each change on our libraries. In those calls he took the time to explain the compiler to me, with a lot of patience, and I am grateful to him for that.

It took until July 2023 to get a game that builds for both Mono and IL2CPP in Unity. These were roughly the steps:

| When | What worked | What made it work |
|---|---|---|
| March 2021 | Our game library compiled | Workarounds in its Clojure code |
| November 2021 | The game ran, but much slower than on the JVM | |
| March 2022 | Calls became fast | Ramsey's `invokeStatic` and polymorphic inline caches |
| December 2022 | The fast version ran in Unity | [Hong](https://github.com/hongheng), an engineer on Golden Island's Unity team, found that `case` hashes differed between `nos` and Unity. Ramsey [moved them](https://github.com/nasser/Magic.Unity/issues/21) to a hash that is the same everywhere |
| July 2023 | The game built and ran on Mono and IL2CPP | Ramsey found the IL patterns that IL2CPP rejects. A pass now rewrites them before each player build |

With `invokeStatic`, a Clojure function call passes real types and skips the var: Ramsey's benchmark ran about 7 times faster. With **[polymorphic inline caches](https://en.wikipedia.org/wiki/Inline_caching#Polymorphic_inline_caching)**, an interop call site remembers the method it found for each type: an untyped method call ran about 30 times faster.

## 2022 to 2023: the compiler leaves the Unity package

The Unity package could also compile Clojure, from a window in the Editor. So MAGIC had two build pipelines: that window in the Unity Editor, and `nos`, its command line. Each had its own copy of the compiler, and the two copies often did not match.

We already compiled our libraries with `nos`. So during a call, I proposed to Ramsey that the package only load compiled code. He agreed. He had already called the window's pipeline [a headache to maintain](https://github.com/nasser/Magic.Unity/issues/12), and he [removed it](https://github.com/nasser/Magic.Unity/issues/20) in November 2022.

My idea was to fix the compiler first, and to add hot reload once the compiler was stable.

MAGIC then had one build pipeline. But the Editor had no compiler. One edit cost a full build and an Editor reload.

In March 2023, Hong put ClojureCLR in the Editor. He wanted to see an edit without a build. So the setup became: develop with ClojureCLR, ship with MAGIC.

## 2026: one compiler again

After 2023, Golden Island's games shipped on MAGIC, and Ramsey no longer had time for it. In 2026 I took over the compiler. I merged its six repositories into [one](https://github.com/flybot-sg/magic), I fixed the causes of the workarounds that Golden Island's libraries carried, and I made each release pass on every library that their platform depends on. [Making Magic stable](https://www.loicb.dev/blog/making-magic-stable) tells that part: the decisions, the tools and the plan.

One result closes this story. Two compilers for one game meant two sets of bugs to fix. As of v0.14.0, the compiler ships in the Unity package again, and it does more than the 2022 window ever did: you save a Clojure file, MAGIC compiles it in memory, and the running game changes with no restart. My colleague [Parth](https://github.com/parth-io) built it. So the setup is now: develop with MAGIC, ship with MAGIC! ClojureCLR is still in the package as a fallback, until our client confirms the hot reload.

This is not all of Arcadia's live coding. Both reload a file when you save it. Arcadia also gave you a REPL inside the running Editor, and a MAGIC Editor starts none. What MAGIC adds is the export: its output goes through IL2CPP.

Golden Island writes its game logic once, in Clojure. The JVM server runs those libraries directly, and MAGIC compiles the same libraries to DLLs for Unity: the Editor, and the iOS and Android players. MAGIC is still open source, so anybody can use it or contribute to it.