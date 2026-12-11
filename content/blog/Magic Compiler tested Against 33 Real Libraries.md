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
aliases:
  - Testing a Clojure Library on Three Compilers
---
## TLDR

Our client depends on more than 30 Clojure libraries that must compile to the CLR with both MAGIC and ClojureCLR. I did port some of our open-source libraries also and I made [magic-conformance](https://github.com/flybot-sg/magic-conformance), which builds and tests a list of libs on both compilers. For that I have a dedicated [image](https://github.com/flybot-sg/ci-clj-clr). I test every [MAGIC](https://github.com/flybot-sg/magic) release on these libs, and as of MAGIC v0.13.0 all of them pass!

## Two compilers for one game

Our client has a card and board game platform. The backend is rewritten in Clojure and packaged to be run on JVM servers. And the frontend is written in C# in Unity. We wanted to be able to reuse our good Clojure game API libraries (they are very generic and well tested, see [Meta-game](https://www.loicb.dev/blog/meta-game)) in our Unity frontend. Of course it is not possible to do that unless we can compile the Clojure code to .NET assemblies for the CLR. This is what [ClojureCLR](https://github.com/clojure/clojure-clr) permits. On top of that, our client was using hot reloading to reload a Clojure file on change inside the Unity Editor.

However, a Unity game for iOS, Android or a console is built with IL2CPP, which converts all .NET code to C++ ahead of time, so the game cannot run code generated at run time. ClojureCLR generates code at run time, through the [DLR](https://learn.microsoft.com/en-us/dotnet/framework/reflection-and-codedom/dynamic-language-runtime-overview), so it works in the Editor but not in the game build, which Unity calls the Player ([details](https://github.com/flybot-sg/magic/blob/main/docs/why-magic.md)). So the Player runs code compiled by [MAGIC](https://github.com/flybot-sg/magic), which compiles Clojure to .NET at build time.

So the Editor and the Player needed to behave the same. I needed a way to prove to myself and to the client that both compilers build every library our gaming platform requires, and pass its tests.

## Why test on both

Edit as of December 2026: since MAGIC v0.14.0, we technically do not need to test on ClojureCLR for our game anymore, since MAGIC is stable and hot reloading works. But it was useful to compare MAGIC and ClojureCLR behaviour on real libraries (there are very few public Clojure libs ported to the CLR).

So it had two advantages: it helps discover bugs in both MAGIC and ClojureCLR, and it ensures all our libs compile, test and run the same in both the Unity Editor (with ClojureCLR) and the Unity Player (with MAGIC).
One caveat is that a run tests on Mono and .NET, not under IL2CPP. A separate [IL2CPP smoke project](https://github.com/flybot-sg/magic/tree/main/unity-examples/magic-unity-smoke) covers IL2CPP, but it cannot run in the CI.

JVM Clojure is the reference. So when MAGIC and ClojureCLR disagree, the test on the JVM says which one is wrong. Sometimes both are wrong: `clojure.datafy` called the wrong method on both CLR compilers. I fixed it in MAGIC first, and the same bug then showed up in ClojureCLR.

**A MAGIC bug: a `deftype` that implements a map interface.** [editscript](https://github.com/juji-io/editscript), a diff library for Clojure data, builds on the JVM and on ClojureCLR. On MAGIC before v0.13.0, `nos build` died on a type of this shape:

```clojure
(deftype Box [m]
  clojure.lang.IPersistentMap
  (count [_] (count m))
  (seq [_] (seq m)))

;; MAGIC: No match binding methodcount
```

`IPersistentMap` gets `count` from three interfaces, and MAGIC tried to bind the written method to one declaration instead of the slot that the three share. I fixed it in MAGIC ([#146](https://github.com/flybot-sg/magic/issues/146)), released in v0.13.0, and editscript now builds straight from upstream.

On top of that, while [making MAGIC stable](https://www.loicb.dev/blog/evolution-of-the-magic-compiler), I fixed the root cause of the workarounds those libraries carried, and each of those fixes could break a library that already worked. So I kept a list of the ported libraries and created a repo to allow me to test all the libs the game platform depended on in one go.

## magic-conformance

So I created [magic-conformance](https://github.com/flybot-sg/magic-conformance) to run a list of libs defined in `libs.edn` on both CLR compilers. It is meant to be used by anyone who wants to test multiple libs at once, and it accepts configuration per library. Here are two entries from the public `libs.edn`, shortened:

```clojure
{robertluo/fun-map
 {:git/url "https://github.com/robertluo/fun-map.git"
  :git/ref "master"
  :magic   {:build {:exclude [robertluo.fun-map.util]}
            :test  {:aliases [:test]
                    :exclude [robertluo.fun-map.util]}}
  :tasks   [build test]}

 sg.flybot/lasagna-pattern
 {:git/url    "https://github.com/flybot-sg/lasagna-pattern.git"
  :git/ref    "main"
  :components {"pattern" {:magic {:test {:exclude [sg.flybot.pullable.rct-test
                                                   sg.flybot.pullable.malli-rct-test]}}
                          :tasks [["bb" "gen-clr-rct"] build test]}}}}
```

[fun-map](https://github.com/robertluo/fun-map) ships no `magic.edn`, so the runner writes the `:magic` map into the clone as one, and excludes a namespace that only runs on the JVM.

[lasagna-pattern](https://github.com/flybot-sg/lasagna-pattern) is a monorepo: the runner finds each component by its `deps-clr.edn`, and `:tasks` runs `bb gen-clr-rct` first, to generate the CLR tests from its rich comment tests ([Rich Comment Tests on the CLR](https://www.loicb.dev/blog/rich-comment-tests-on-the-clr)).

Your repo needs two files: a `bb.edn` with one dependency on the runner, and your `libs.edn`. Then `bb check-all` walks `libs.edn`. For each library it clones the repo, writes the build config from `libs.edn` if the repo ships none, then builds and tests it on both compilers:

- `nos build` and `nos test`, on MAGIC (`nos` is Nostrand, MAGIC's CLI)
- `cljr -X:test`, on ClojureCLR (`cljr` is its CLI)

To check only one lib, you can use `bb check <lib>`.

Here is the end of a run on the public `libs.edn`, in December 2026 on MAGIC v0.14.0:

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

## The ci-clj-clr image

In order to run these libraries on the JVM, on the CLR via ClojureCLR and on the CLR again but via MAGIC, I made an image, [ci-clj-clr](https://github.com/flybot-sg/ci-clj-clr), that we use in all our internal libraries. This image also contains Babashka, which runs magic-conformance, and Node.js, for the libraries that also compile to ClojureScript. Each tag pins one MAGIC release and one build of our ClojureCLR fork, so a run can be reproduced later, and every MAGIC release ships a new image.

## Where it stands

Internally, I have another repo that depends on magic-conformance and uses ci-clj-clr in its CI to run 33 libs, and I got all of them to pass on 11 September 2026!

Actually, to be a bit more specific, they passed on MAGIC v0.13.0 and on ClojureCLR 1.11.0-flybot5, a build of our [fork](https://github.com/flybot-sg/clojure-clr) with our custom fixes, because we noticed that ClojureCLR also had some bugs.

Edit as of December 2026: For the coming v0.15.0, there won't be the need to package ClojureCLR, since MAGIC can run fine in the Unity Editor now (v0.14.0 added hot reloading support with MAGIC). So we likely won't maintain this fork, as it is time consuming.

I run the conformance on every new MAGIC release.