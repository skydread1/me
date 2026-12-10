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

[MAGIC](https://github.com/flybot-sg/magic) is a self-hosted Clojure-to-CLR compiler, so its repo commits the DLLs of the compiler and of the standard library next to their sources. Every rebuild used to change every DLL, so I could not tell which ones a change impacted, and a hash change in MAGIC's runtime silently broke 17 of them. Once I made the compilation deterministic, CI could compare every committed DLL byte for byte with a fresh rebuild, and `git status` now shows exactly which DLLs a change impacted.

## Why MAGIC commits its own DLLs

[MAGIC](https://github.com/flybot-sg/magic) is a Clojure-to-CLR compiler written in Clojure by [Ramsey Nasser](https://nas.sr/about/). At [Flybot](https://www.flybot.sg), we use it to run Clojure in Unity games, including on mobile and consoles. For the progress on MAGIC throughout the years you can check [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler).

Let's focus on the fact that MAGIC compiles itself, it is **self-hosted**. The previous version DLLs are used to compile the next version of the compiler. This is called **bootstrapping**.

The repo also commits some other DLLs for the standard library (`clojure.core`, `clojure.spec.alpha`, `clojure.pprint`...). We need them because `nos`, MAGIC's CLI, loads them at startup, and Unity loads them in the Editor and in the players.

So we have 3 folders that hold committed DLLs:
- `nostrand/references/` for `nos`, the MAGIC CLI.
- `magic-unity/Runtime/magic/` for the runtime and stdlib DLLs that Unity games load.
- `magic-unity/Editor/Compiler/` for the compiler in the Unity Editor.

Since we need previous DLLs to compile the next version, every time I fix something, I have to bootstrap. I do this in 2 separate commits for clarity. One commit with the source change (Clojure change for the compiler or stdlib or a C# change for the runtime) and then one commit with the new DLLs impacted by the source change.

So in the repo git log, you will often see pairs like this:

```
8ae40888 chore(bootstrap): refresh typed-passes DLL for proxy-super shadowed-this fix
7b639c7b fix(compiler): resolve proxy-super base type from enclosing proxy
```

If hypothetically, I forget to commit the new DLLs, my source does not match what my DLLs would run anymore. That is **drift**. It is sneaky, because it will not show up right away; technically, the compiler still works, it just does not contain this fix. But since the source shows the fix, it causes confusion when the bug hits.

## May 2026: Claude Code picks the DLLs

Now what I wanted to actually commit was not all DLLs but only the ones impacted by a source change. The problem is that the compiler was not deterministic: every rebuild produced different bytes for every DLL, whether the change touched it or not. So after a bootstrap, `git status` listed every committed DLL as modified.

So a temporary solution was to have Claude Code pick up the DLLs that were impacted since it could go through each in no time so I could have only the relevant DLLs that changed for the fix. It was good at it. For instance, for the port of `:extend-via-metadata` ([#13](https://github.com/flybot-sg/magic/issues/13)), it refreshed `core_deftype`, `clojure.core.protocols` and `Clojure.dll` in [one commit](https://github.com/flybot-sg/magic/commit/424e0ceb25a6599816c2e104c66d62b3189a5126): three DLLs for one change, all correct.

But that cannot work as a long-term solution because that is not how we should use an LLM in my opinion. The LLM should make the deterministic tool, not be the tool itself.

## Example of source-DLL mismatch

On 21 May 2026, I changed `hasheq`, the function MAGIC's runtime uses to hash Clojure values, so that strings and maps hash as they do on JVM Clojure ([bc629a67](https://github.com/flybot-sg/magic/commit/bc629a6702001240352f2fd808736a198ca19290)). If you read [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler), this is the end of the story of [Hong](https://github.com/hongheng)'s bug in 2022: Ramsey moved `case` to Murmur3 back then, and in 2026 I moved the record hashes to Murmur3 too and made the string hashes match JVM Clojure's.

What happened in 2022 is that we saw our game throw "Not a valid card" in Unity, while the same code worked with `nos`. The failing code was just a `(map :id cards)`: in Unity, it returned nil for every card.

A card was a record with four fields: `id`, `num`, `suit` and `deck-id`. When you call `(:id card)`, the record looks up the field in its `valAt` method, and MAGIC compiles that method from a `case` on the keyword. Decompiled to C#, this is the `valAt` that MAGIC generated for the card record back then:

```csharp
public object valAt(object _param1, object _param2)
{
  object o = _param1;
  switch (Util.hash(o) & 3)
  {
    case 0:
      if (o == (object) Keyword.intern((string) null, "id"))
        return this.id;
      break;
    case 1:
      if (o == (object) Keyword.intern((string) null, "num"))
        return this.num;
      break;
    case 2:
      if (o == (object) Keyword.intern((string) null, "suit"))
        return this.suit;
      break;
    case 3:
      if (o == (object) Keyword.intern((string) null, "deck-id"))
        return this.deck-id;
      break;
  }
  return RT.get(this.__extmap, _param1, _param2);
}
```

Think of it as 4 lockers, numbered 0 to 3. At compile time, the compiler hashes each keyword and keeps the last 2 bits of the hash (`& 3`), which gives a number from 0 to 3. That number is the locker of the field: `:id` goes in locker 0, `:num` in locker 1, and so on. The compiler then writes these locker numbers into the DLL, as the `case 0:`, `case 1:`..., and nothing updates them until the DLL is compiled again.

At runtime, `(:id card)` does the same thing: it hashes `:id`, keeps the last 2 bits, opens that locker, and checks that the keyword inside really is `:id` (what you see in the `if` statements). If it is not, it looks in `__extmap` instead, the map that holds the extra keys you `assoc` on a record.

But in the client's Unity, its Mono runtime was returning nil for the field lookup all the time which made no sense. So it means none of the "if" matched which means the locker number was not matching. `case` hashed the keyword with .NET's `GetHashCode`, so the hash of `:id` came from the `GetHashCode` of "id". But .NET lets the runtime decide how to hash, and each runtime ships its own algorithm in its standard library:

|                       | JVM Clojure                 | `nos` (Mono)           | Unity Editor (Mono)    | IL2CPP                 |
| --------------------- | --------------------------- | ---------------------- | ---------------------- | ---------------------- |
| String hash algorithm | `31 * h + c`, fixed by Java | Marvin, from .NET Core | the .NET Framework one | the .NET Framework one |
| Hash of `"id"`        | 3355                        | 1717058959             | 287061489              | 287061489              |
| Hash of `:id`         | 1014122589                  | -910406900             | -1765298115            | -1765298115            |
| Locker of `:id`       | same on every JVM           | 0                      | 1                      | 1                      |

We did not know all this at the time. I computed these numbers for this article, with the 2022 keyword hash code, on the standard library of each runtime. IL2CPP converts the same Unity library to C++, so it hashes like the Unity Editor.

JVM Clojure's `case` also hashes keywords with `hashCode`, and the hash of a keyword also comes from the hash of its name. So MAGIC copied JVM Clojure faithfully! The difference is that Java fixes how a string is hashed: `"id"` is 3355 on every JVM. .NET does not enforce anything!

So the DLL compiled with `nos` had `:id` in locker 0, but Unity looked for it in locker 1:

```mermaid
flowchart LR
    subgraph compile["Compile time, with nos on Mono"]
        c1[":id hashes to -910406900<br/>last 2 bits: locker 0"] --> c2["the DLL says:<br/>locker 0 holds :id<br/>locker 1 holds :num<br/>locker 2 holds :suit<br/>locker 3 holds :deck-id"]
    end
    subgraph run["Runtime, in Unity (Editor and IL2CPP)"]
        r1[":id hashes to -1765298115<br/>last 2 bits: locker 1"] --> r2["open locker 1:<br/>:num is not :id"]
        r2 --> r3["look in __extmap:<br/>empty"]
        r3 --> r4["(:id card) returns nil,<br/>so no card is valid"]
    end
    c2 -->|"the DLL ships<br/>in the game"| r2
```

Ramsey fixed it by making `case` call `Util.hasheq` instead of `Util.hash` ([7d487137](https://github.com/flybot-sg/magic/commit/7d487137b0ddb54f49e3d75aed20a04736178c4a)), and by making `Util.hasheq` hash the characters of a string with Murmur3 instead of asking .NET ([de40872b](https://github.com/flybot-sg/magic/commit/de40872b14b72d870f5c6606e729316661cd4b6c)). Since then, a keyword hashes to the same number on every runtime.

I was digressing a bit, going back to my point on the DLLs drifting, this `hasheq` fix impacted DLLs everywhere (including the stdlib) since it is used in `case` even though we had only touched the C# runtime (`Clojure.dll`) and I forgot to pick the stdlib in my bootstrap commit...

One minute after the `hasheq` commit, I committed the refreshed DLLs ([1b898f5d](https://github.com/flybot-sg/magic/commit/1b898f5d639f83c20f167d3b92ec42a3eb1648d6)). That commit came from `dotnet build`, which rebuilt the compiler and the `clojure.core` family. But the 17 other standard library DLLs, such as `clojure.spec.alpha`, `clojure.pprint` or `clojure.test`, are rebuilt by another task, `bb refresh-stdlib`. I did not suspect that a change in `Clojure.dll` could impact them, so my prompt never put them in scope.

Seven weeks later, on 9 July, validating any value against a spec regex op (`s/cat`, `s/*`, `s/alt`...) threw on MAGIC ([#40](https://github.com/flybot-sg/magic/issues/40)):

```clojure
(clojure.spec.alpha/valid? (clojure.spec.alpha/cat :a number?) [1])
;; => No matching clause: :clojure.spec.alpha/pcat
```

CI could not catch it either: since every rebuild changed every DLL, it could not compare them with the committed ones.

## "why not make the compiler deterministic then?"

As I was explaining this bug to my colleague, he mentioned very casually: "why not make the compiler deterministic then?". So be it.

To find what made the bytes change, I compiled the same namespace twice, disassembled both DLLs into IL text with `monodis`, and diffed them. Then I did the same on two machines: my Mac with Mono 6.14, and a Linux container with Mono 6.12. I (and my friend Claude) found four causes.

### Member order

Take this small `reify`:

```clojure
(reify
  System.IDisposable (Dispose [_] ...)
  Object             (ToString [_] ...))
```

Compiled twice in a row, it used to emit its two methods in two different orders:

| Method order in the DLL | Run 1      | Run 2      |
| ----------------------- | ---------- | ---------- |
| First                   | `Dispose`  | `ToString` |
| Second                  | `ToString` | `Dispose`  |

The compiler collected those methods in a map keyed by `MethodInfo`, the .NET object that describes a method. It is the same idea as the lockers of `case`: a hash map orders its keys by their hash. But the CLR hashes a `MethodInfo` by identity, with a number it picks in each process, so the order changed at every build! Five places in the compiler iterated maps like this, keyed by `MethodInfo`, `Type` or `Var`, and they now sort their entries first, for instance by the full signature of the method.

Also, to sort, you need to compare two strings, and the default string comparison of .NET follows the language rules of the machine, like a dictionary would. .NET calls those rules the **culture** of the machine, and such a comparison is **culture-sensitive**. For instance, French compares the accents from the end of the word, so on Mono, the same words sort differently on an English and on a French machine:

| Comparison                              | Sorting `côté`, `coté`, `côte`, `cote` | Sorting `Loïc`, `Lois` |
| --------------------------------------- | -------------------------------------- | ---------------------- |
| Default, on an English machine          | `cote coté côte côté`                  | `Loïc Lois`            |
| Default, on a French machine            | `cote côte coté côté`                  | `Loïc Lois`            |
| `String.CompareOrdinal`, on any machine | `cote coté côte côté`                  | `Lois Loïc`            |

Most languages do not have this problem because they sort strings by the codes of their characters, what we call **ordinal** sorting. For some reason, the CLR does not do that by default, but it provides a way to do it: `String.CompareOrdinal`. It ignores the culture, and the codes of the characters are the same on every machine. So the fix was simply to use it in every sort of the compiler. It is a bit opinionated, since I do not use the default sorting of the CLR but the one of the JVM. I guess the CLR never made ordinal its default because it would break the existing programs that rely on the culture-sensitive one.

### Source paths

Next, every `def` stores the path of its source file in its `:file` metadata, and MAGIC used to store the absolute path. So the bytes depended on where the repo was cloned. It is now the load-relative path, `clojure/zip.clj` instead of `/home/me/.../clojure/zip.clj`, as on JVM Clojure. Simpler one.

### MVID and timestamp

Two noise values in each DLL were also preventing determinism: the build time, and the **MVID** (a GUID that identifies the module and is random on every run). The C# compiler has a `-deterministic` flag for that, but `Reflection.Emit`, which MAGIC uses to write its DLLs at build time, has no such option. So the ugly-but-valid trick is to have MAGIC patch the bytes once the DLL is saved: it writes zero into both fields, hashes the whole file with SHA-256, and writes that hash into the MVID.

For instance, `clojure.zip` was rebuilt twice before the fix, in May and in July 2026, without any change to its source:

| Build of `clojure.zip` | Timestamp               | MVID                                   |
| ---------------------- | ----------------------- | -------------------------------------- |
| 21 May 2026            | 2026-05-21 02:35:31 UTC | `629c183b-6b8a-41c1-ab5e-47e4a830605c` |
| 9 July 2026            | 2026-07-09 08:56:25 UTC | `b1945e62-504b-4c44-b938-5574458f15c2` |
| After the fix          | 0                       | `e6302227-abca-4d26-93ae-74b4a1cb583d` |

After the fix, every rebuild writes the same two values, since the MVID now comes from the content of the DLL.

### Generated names

Every anonymous fn compiles to a generated type, with a name such as `<fn>__49`. That number came from counters shared by the whole process. The problem is that `nos` uses those counters before it compiles any file. And since the counter was global, a change in one file would affect generated type names of all subsequent files.

I only found this one a week after I thought the work was done: on 13 July, a Linux container with Mono 6.12 had rebuilt all 73 committed DLLs of my Mac byte for byte. It was the new byte diff that caught it: adding one `#()` to `nostrand/core.clj` made CI report about 60 standard library DLLs as drifted. The only difference in each was one number. This is `monodis` on the committed `clojure.core.clj.dll`, before and after the fix:

```text
before:
<magic>nostrand_core$loading__18065__auto____44
<magic>nostrand_core$<fn>__49

after:
<magic>nostrand_core$loading__18065__auto____0
<magic>nostrand_core$<fn>__0
```

Before the fix, `__49` was simply the value of the counter after `nos` booted, and the extra `#()` turned it into `__50` in `clojure.core`, and the same +1 everywhere else. Now the counters reset before each file that MAGIC compiles to a DLL ([#64](https://github.com/flybot-sg/magic/issues/64)), so the names only depend on the namespace and the toolchain.

Finally, on 24 July 2026, MAGIC v0.11.0 shipped all these fixes: every DLL that MAGIC compiles now rebuilds byte for byte, on my Mac and on the Linux CI. I was very happy, maybe too much since it is not without flaw.

## August 2026: Ramsey's concern

When I described the counter reset to Ramsey on a call, he pointed out that it could make two names collide. Clojure guarantees that a `gensym` name is unique in the whole process, and well, the reset breaks that guarantee: two files compiled in the same build can now get the same name.

Most of the time it does not matter, since locals are lexical and every generated type lives in the DLL of its own file. It only matters when a namespace is split across several files with `(load ...)`, and a macro in both files `def`s a var with a gensym name. Nothing in MAGIC or its standard library does that. But I could reproduce it with a small project:

```clojure
;; src/collide/main.clj
(ns collide.main)

(defmacro defslot [reader-name value]
  (let [g (gensym "slot")]
    `(do
       (def ~g ~value)
       (defn ~reader-name [] ~g))))

(load "part_a")
(load "part_b")

;; src/collide/part_a.clj
(in-ns 'collide.main)
(defslot read-a :from-a)

;; src/collide/part_b.clj
(in-ns 'collide.main)
(defslot read-b :from-b)
```

`nos build` compiles each loaded file to its own DLL, so both files reset the counter, and both calls of `defslot` expand with the same name:

```clojure
;; part_a.clj
(do (def slot10001 :from-a)
    (clojure.core/defn read-a [] slot10001))

;; part_b.clj
(do (def slot10001 :from-b)
    (clojure.core/defn read-b [] slot10001))
```

The second `def` replaces the first, so `read-a` returns the value of `part_b`, with no error and no warning. Loading the same files from source does not reset the counter, so there the names differ and both readers are right:

|                  | Loaded from source | Compiled to DLLs by `nos build` |
| ---------------- | ------------------ | ------------------------------- |
| Name in `part_a` | `slot2111`         | `slot10001`                     |
| Name in `part_b` | `slot2116`         | `slot10001`                     |
| `(read-a)`       | `:from-a`          | `:from-b`                       |
| `(read-b)`       | `:from-b`          | `:from-b`                       |

So Ramsey was right! The fix is tracked in [#141](https://github.com/flybot-sg/magic/issues/141), and it is still open.

## The actual drift check

On every pull request, CI rebuilds everything from the committed sources and compares the result with the committed files:

```mermaid
flowchart TB
    pr["pull request:<br/>sources and committed DLLs"] -->|"bb build"| boot["compiler and clojure.core family<br/>rebuilt"]
    boot --> start
    subgraph drift["bb check-drift"]
        start((" ")) -->|"bb regen-callsites"| cs["C# templates<br/>regenerated"]
        cs -->|"bb refresh-stdlib"| std["rest of the stdlib<br/>rebuilt"]
        std -->|"bb refresh-nostrand"| nos["nostrand DLLs<br/>rebuilt"]
    end
    nos -->|"same bytes as the commit"| pass["clean working tree:<br/>CI passes"]
    nos -->|"different bytes"| fail["modified files:<br/>CI fails and lists them"]
```

If a file changed, something was not refreshed, and CI prints what drifted:

```text
Drift detected: a generated file or committed DLL is stale.
The working tree now holds the refreshed version of each path below.
Commit them if the drift is expected (chore(bootstrap): refresh ...);
investigate before reverting if not.

 M magic-unity/Runtime/magic/clojure.spec.alpha.clj.dll
 M nostrand/references/clojure.spec.alpha.clj.dll
```

Only `Clojure.dll` and `Magic.Runtime.dll` are not compared, since they embed the commit SHA.

We can now see exactly which DLLs a change impacted, even when the source diff does not tell. For instance, two compiler fixes from July and August 2026:

| Compiler fix                                                                                   | DLLs that changed          |
| ---------------------------------------------------------------------------------------------- | -------------------------- |
| Load UInt64 constants as raw bits ([#88](https://github.com/flybot-sg/magic/issues/88))         | 1: `magic.core`            |
| Keep the inline when an intrinsic declines ([#123](https://github.com/flybot-sg/magic/issues/123)) | 71: compiler and stdlib |

The diff is also a review tool. Since only the impacted DLLs move, an unexpected DLL in the list is a proof that something has more effect than we think. I often ask Claude Code to look at that list after a change and tell me if anything looks suspicious. So Claude Code is still in the loop, but now it reviews the output of a deterministic tool instead of being the tool.

So `git log` on one DLL now lists only the commits that really changed it, which simplified debugging a lot.

## Credits

This work would not exist without these people:

- [Ramsey Nasser](https://nas.sr/about/), for creating MAGIC, and for pointing out that the counter reset breaks the uniqueness of gensym names.
- [Hong](https://github.com/hongheng), for the 2022 "Not a valid card" report, which showed that keyword hashes differ between runtimes.