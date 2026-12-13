---
tags:
  - clojure
  - testing
  - dotnet
  - clr
  - magic
date: 2026-09-16
repos:
  - [rct-clr, "https://github.com/flybot-sg/rct-clr"]
  - [rich-comment-tests, "https://github.com/robertluo/rich-comment-tests"]
  - [magic, "https://github.com/flybot-sg/magic"]
rss-feeds:
  - all
  - clojure
---
## TLDR

[Rich Comment Tests](https://github.com/matthewdowney/rich-comment-tests) only runs on the JVM and I wanted to have it somehow run on the CLR, hence [rct-clr](https://github.com/flybot-sg/rct-clr). It extracts the comment block assertions on the JVM and writes a plain `.cljc` test file the CLR runs. While doing this I noticed that the way `;=>` was evaluated was too permissive so I modified a bit its behaviour on [Robert Luo's fork](https://github.com/robertluo/rich-comment-tests) of RCT, which we use at Flybot.

## Intro
[Rich Comment Tests](https://github.com/matthewdowney/rich-comment-tests) only runs on the JVM and I wanted to have it somehow run on the CLR, hence [rct-clr](https://github.com/flybot-sg/rct-clr). It extracts the comment block assertions on the JVM and writes a plain `.cljc` test file for the CLR to run. While doing this I noticed that the way `;=>` was evaluated was too permissive so I modified a bit its behaviour on [Robert Luo's fork](https://github.com/robertluo/rich-comment-tests) of RCT, which we use at Flybot.

## Make `;=>` less permissive
First, in our projects at Flybot, we do not use upstream RCT from [Matthew Downey](https://github.com/matthewdowney/rich-comment-tests) but a fork made by [Robert Luo](https://github.com/robertluo/rich-comment-tests).
Robert's fork adds a few things, notably:
- `throws=>>` operator for expected exceptions
- it swaps the argument order of `=>` to match the `(is (= expected actual))` reading

Another change I wanted to make was for how `;=>` behaves. Its meaning changed several times, in two repos, as the timeline below shows:

```mermaid
timeline
    title What the expectation after => means
    section Upstream RCT
        Until Dec 2022 : code, evaluated
        Dec 2022 : data, compared as written
    section Robert's fork
        Feb 2023 : forks upstream, keeps data
        Apr 2025, v1.1.78 : code, but data when the evaluation throws
        Sep 2026, v1.1.82 : always code
```

In upstream RCT, the expression after `;=>` is **data**, compared literally. Matthew Downey chose this on purpose in December 2022 ([#6](https://github.com/matthewdowney/rich-comment-tests/pull/6)).

Robert's fork went the other way in v1.1.78: it evaluates the expression as **code**, but if the evaluation throws, it silently compares the datum instead. Robert marked that catch as a workaround in his own code. So the expression after `;=>` can be either code or data, which is first a bit confusing but second... more difficult to extract in our rct-clr project, which had to copy the same fallback into the generated test file (that is what led me to actually consider improving it on the JVM side: two birds, one stone.)

Concretely, consider two expectations of the same shape:

```clojure
(list :a)   ;=> (:a)
(list :a 1) ;=> (:a 1)
```

- `(:a)` throws on arity, falls back to the datum so the assertion passes.
- `(:a 1)` is a valid keyword lookup returning `nil`, so the assertion fails.

It is counterintuitive and prone to error, we should pick a side: code or data?

I kept Robert's choice to have the expectation as **code**, and removed the fallback so `;=>` now always evaluates, and a quote is how you compare to **data**. I opened [#11](https://github.com/robertluo/rich-comment-tests/issues/11) and sent [#13](https://github.com/robertluo/rich-comment-tests/pull/13), and Robert merged it. It shipped in [v1.1.82](https://github.com/robertluo/rich-comment-tests/releases/tag/v1.1.82). It matches how you would write the same assertion by hand in a `deftest` also for instance. It feels more natural.

So now we have cleaner expectations, all the following expressions pass:

```clojure
(list :a)   ;=> '(:a)
(list :a)   ;=> [:a]
(list :a 1) ;=> '(:a 1)
(list :a 1) ;=> [:a 1]
(map inc [1 2]) ;=> (list 2 3)
(map inc [1 2]) ;=> [2 3]
```

Two benefits result from this. The expectation now evaluates **after** the form it describes, so `(def m {:a 1}) ;=> #'m` works. Also an expectation that throws reports at its own line so subsequent assertions in the block are still evaluated.

This is technically a breaking change. An expectation that relied on the fallback now reports an error: a list that throws when evaluated, such as `(nil 4 3 2 1)` or `(:a)`, or a symbol with no var. Clients just have to swap the parentheses for brackets, or add a quote, to get the suite green again like in any deftest. Realistically, it is trivial to update: among the 30 repos where we use RCT at Flybot, with around 5000 `;=>` assertions, only 32 assertions needed to be updated.

So a small recap on the differences between the three `;=>` logics:

| `;=>` expectation             | upstream            | Robert's fork, v1.1.78           | Robert's fork, from v1.1.82              |
| ----------------------------- | ------------------- | -------------------------------- | ---------------------------------------- |
| `[0 1 2]`, `{:a 1}`, `"text"` | compared as written | compared as written              | compared as written                      |
| `(inc 1)`                     | the list `(inc 1)`  | evaluates to `2`                 | evaluates to `2`                         |
| `n`, a var holding `42`       | the symbol `n`      | evaluates to `42`                | evaluates to `42`                        |
| `(no-such-fn 1 2)`            | compared as a list  | error hidden, compared as a list | error at its own line                    |
| `(nil 4 3 2 1)`               | compared as written | throws, then compared as written | error: write `[nil 4 3 2 1]` or quote it |
| `a`, with no var named `a`    | the symbol `a`      | throws, then the symbol `a`      | error: write `'a`                        |

## "Porting" to the CLR

Our Clojure libraries run on two platforms, the JVM and the CLR. For the CLR, it runs on both [ClojureCLR](https://github.com/clojure/clojure-clr) and [MAGIC](https://github.com/flybot-sg/magic). MAGIC exists to run Clojure in Unity games on iOS, Android and consoles: it compiles everything ahead of time, because Unity's IL2CPP backend cannot run code generated at runtime (see [Evolution of the MAGIC Compiler](https://www.loicb.dev/blog/evolution-of-the-magic-compiler)).

The "classic" route is to port RCT, which means porting the two libraries it depends on.

First dep, **[tools.namespace](https://github.com/clojure/tools.namespace)** finds the namespaces. David Miller ported it as [`clr.tools.namespace`](https://github.com/clojure/clr.tools.namespace), and ClojureCLR runs it today: the test runner behind `cljr -X:test` depends on it. MAGIC cannot load it, because its dependency [`clr.tools.reader`](https://github.com/clojure/clr.tools.reader) needs `clojure.lang.Reflector`, a class that MAGIC's runtime drops in order to compile every call ahead of time for Unity ([details](https://github.com/flybot-sg/magic/blob/main/docs/porting-libraries-to-magic.md)). So that was already blocking us on MAGIC.

Second dep, **[rewrite-clj](https://github.com/clj-commons/rewrite-clj)** reads the source, and nobody has ported it yet. It targets Clojure and ClojureScript only. This then blocks both MAGIC and ClojureCLR.

So the port is possible for ClojureCLR: port `rewrite-clj`, then add reader conditionals to RCT itself, since it uses Java classes such as `java.io.File`. On MAGIC we would also need to fork `clr.tools.reader` and replace the code that uses reflection at runtime.

My colleague [Parth](https://github.com/parth-io) had the idea that bypasses the need to do all that: the CLR never needs RCT at all. Extract on the JVM, emit a plain test file, let the CLR run that. He wrote the first version, and it became [rct-clr](https://github.com/flybot-sg/rct-clr).

It plays well with how we would often run the RCT tests in JVM projects: you either call RCT's runner directly, or wrap it in a `deftest` so [Kaocha](https://github.com/lambdaisland/kaocha) or the [Cognitect runner](https://github.com/cognitect-labs/test-runner) drives it as part of the normal suite.

So the CLR path is basically one more way to turn the blocks into `deftest`s.
The diagram below adds the CLR path to those two:

```mermaid
flowchart LR
    src["src/**.clj, .cljc<br/>^:rct/test blocks"]

    subgraph jvm["JVM"]
        direct["RCT runner<br/>run-tests-in-file-tree!"]
        wrapped["RCT in a deftest<br/>kaocha, cognitect"]
        gen["rct-clr.gen<br/>rewrite-clj + tools.namespace"]
    end

    subgraph clr["CLR"]
        run["clojure.test<br/>+ matcho"]
    end

    src --> direct
    src --> wrapped
    src --> gen
    gen --> out["generated .cljc<br/>plain deftest"] --> run
```

So `rct-clr` is actually a deftest file generator on the JVM, and both CLR compilers run the file it writes. On ClojureCLR, `cljr -X:test` runs it with David Miller's [port](https://github.com/dmiller/test-runner) of the Cognitect test-runner. On MAGIC, `nos test` runs it with `clojure.test` directly. In retrospect, `rct-clr` was not the best name: it does not run RCT on the CLR, it turns RCT blocks into `deftest`s. I should have called it `rct->deftest` or something like that.

How the generator works is that it scans the source directories, loads each namespace, finds every `^:rct/test` block, and writes the assertions into one `.cljc` file:

```bash
clojure -M:dev -m rct-clr.gen \
  -o test-clr/my_project/rct_generated_test.cljc \
  -n my-project.rct-generated-test
```

I advise writing the file to a CLR-only directory such as `test-clr/`, not to `test/`. A ClojureScript build that discovers tests in `test/` would load it, and ClojureScript rejects [matcho](https://github.com/healthsamurai/matcho)'s `ns` form. For instance, [lasagna-pattern](https://github.com/flybot-sg/lasagna-pattern), which targets the JVM, JS and the CLR, generates into `test-clr/` for that reason ([#35](https://github.com/flybot-sg/lasagna-pattern/pull/35)).

That file depends on `clojure.test` and [matcho](https://github.com/healthsamurai/matcho) and nothing else, which is why both CLR compilers can run it. The `(comment ...)` blocks stay the single source of truth, and the CLR runs the same assertions as the JVM.

Two platform details come with that.

- **Reader conditionals** work as usual, and the generator extracts only the `:cljr` branch. So `(platform) ;=> #?(:clj :jvm :cljr :clr)` compares against `:jvm` on the JVM and `:clr` on the CLR.
- **A `throws=>>` block** emits `catch System.Exception`. A generated helper hands you `:error/class`, `:error/message` and `:error/data` to match on.

One case is a bit tricky: a `#?` in the test expression itself breaks the JVM runner. rewrite-clj turns it into `(read-string "#?(...)")`, and evaluating that throws `Conditional read not allowed`:

```clojure
^:rct/test
(comment
  ;; breaks on the JVM: the test expression is a reader conditional
  #?(:clj  (.getMessage (ex-info "boom" {}))
     :cljr (.Message (ex-info "boom" {})))
  ;=> "boom"
  )
```

Move the interop into a function instead, and call that function from the block:

```clojure
(defn error-message [e]
  #?(:clj (.getMessage e) :cljr (.Message e)))

^:rct/test
(comment
  (error-message (ex-info "boom" {})) ;=> "boom"
  )
```

[rct-clr#10](https://github.com/flybot-sg/rct-clr/issues/10) tracks a fix in RCT.

## matcho

A `;=>>` expectation is a matcho pattern rather than an equality check, so the generator cannot make it a `clojure.test/is`. It emits a matcho call:

```clojure
;; source
(api-response {:users []}) ;=>> {:status 200 :body {:users []}}

;; generated (simplified)
(matcho.core/assert {:status 200, :body {:users []}} (api-response {:users []}))
```

And `matcho` is not ported to the CLR. It is one reader conditional away to do so (see [my PR](https://github.com/HealthSamurai/matcho/pull/11)). Until it is merged, we run the generated tests with [my fork](https://github.com/flybot-sg/matcho), on its `clr-support` branch. On the CLR, RCT is not there to bring matcho in, so each project declares it in its `deps-clr.edn`.


## Wrapping up
Wrapping up, we use the fork of JVM RCT and use our deftest-generator `rct-clr` on the latter and all our libs can run RCT on both JVM and the CLR. If someone ports `rewrite-clj` and adds reader conditionals to RCT itself, RCT could run on ClojureCLR. Not on MAGIC though: `clr.tools.reader` needs `clojure.lang.Reflector` for runtime reflection, and MAGIC's runtime does not have it.