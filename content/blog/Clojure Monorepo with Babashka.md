---
tags:
  - clojure
  - babashka
  - architecture
  - devops
  - lasagna-pattern
date: 2026-02-17
repos:
  - - lasagna-pattern
    - https://github.com/flybot-sg/lasagna-pattern
rss-feeds:
  - all
  - clojure
---
## TLDR

How we run lasagna-pattern, our Clojure monorepo of libraries and example apps: each component has its own `deps.edn`, and one root `bb.edn` runs the same tasks on all of them, unless a component defines its own.

## Monorepos are back on the menu
Back in the day, monorepos were common, then the microservices mania made people split their projects into a lot of subprojects, and lots of them ended up having to maintain so many workflows in the name of "decoupling". Now, going back to monorepos is coming back into people's minds and I like it. There are a few ways to do it in Clojure, and in this article I share the one we use at Flybot in our lasagna-pattern project as an example.

## Monorepo in Clojure
I call `monorepo` the repo holding all the `components` for the different "services".

In Clojure, most monorepos start with a single root `deps.edn` and one alias per job, one for `dev`, one for `test` etc. It works fine for a few aliases but then it can become cumbersome for big projects. It got a bit verbose in an old version of our website that was using a Clojure JVM backend and a React ClojureScript web frontend, but also a React Native ClojureScript frontend: here is the [deps.edn](https://github.com/skydread1/flybot.sg/blob/master/deps.edn)

```clojure
{:deps  {;; both frontend and backend
         org.clojure/clojure    {:mvn/version "1.11.1"}
         sg.flybot/lasagna-pull {:git/url "..." :git/sha "..."}
         ...
         ;; backend
         aleph/aleph            {:mvn/version "0.6.3"}
         robertluo/fun-map      {:mvn/version "0.5.110"}
         datalevin/datalevin    {:mvn/version "0.8.21"}
         ...}
 :paths ["server/src" "common/src" "resources"]
 :aliases
 {;; JVM options to make datalevin work with java version > java8
  :jvm-base   {:jvm-opts [...]}
  :server/dev {:extra-paths ["config" "target" "common/test" "server/test"]}
  ;; use for both web and mobile
  :client     {:extra-deps  {org.clojure/clojurescript {:mvn/version "1.11.121"}
                             re-frame/re-frame         {:mvn/version "1.3.0"}
                             ...}
               :extra-paths ["client/web/src" "client/common/src" ...]}
  ;; deps for react native - use with :client
  :mobile/rn  {:extra-deps  {org.clojure/clojurescript {:mvn/version "1.10.773"} ;; last version causes error
                             ...}
               :extra-paths ["client/mobile/src"]}
  :mobile/ios {:main-opts ["--main" "figwheel.main" "--build" "ios" "--repl"]}
  :web/dev    {:main-opts ["--main" "figwheel.main" "--build" "dev" "--repl"]}
  ...}}
```

I needed to explain in a dedicated doc (linked in the README) what command to run to start either just the server with a prebuilt frontend, or the server plus the web frontend in dev mode, or the server plus the React Native frontend, and what to do to deploy... you get the idea, it was hard to grasp.

```bash
# backend only (for a UI, build main.js first: clj -T:build js-bundle)
clj -M:jvm-base:server/dev

# backend + web frontend with hot reload
# first: delete resources/public/main.js and node_modules,
# and check that index.html loads cljs-out/dev-main.js
clj -M:jvm-base:client:web/dev

# backend + React Native frontend on the iOS simulator
# first: npm install, then pod install in ios/
clj -M:jvm-base:client:mobile/rn:mobile/ios
npm run ios   # in another terminal

# tests
clj -M:jvm-base:server/test
clj -M:jvm-base:client:web/test

# js bundle + uberjar, then the container image pushed to ECR
clj -T:build uber+js
clj -T:jib build
```

I could have "encapsulated" (more like hidden) these different commands in a bb.edn like so:

```clojure
{:tasks
 {dev-server {:doc  "Backend REPL"
              :task (clojure "-M:jvm-base:server/dev")}
  dev-web    {:doc  "Backend + web frontend with hot reload"
              :task (clojure "-M:jvm-base:client:web/dev")}
  dev-ios    {:doc  "Backend + React Native frontend (then npm run ios)"
              :task (clojure "-M:jvm-base:client:mobile/rn:mobile/ios")}
  test       {:doc  "Backend and web tests"
              :task (do (clojure "-M:jvm-base:server/test")
                        (clojure "-M:jvm-base:client:web/test"))}
  build      {:doc  "js bundle + uberjar"
              :task (clojure "-T:build uber+js")}
  image      {:doc  "Container image pushed to ECR"
              :task (clojure "-T:jib build")}
  ...}}
```

That would solve the convenience problem but not the classpath mess. It was for instance impossible to start a client without the server: every alias loaded all of `server/src`, etc.

The best solution we found that suits our needs is to keep a `deps.edn` for each component, refer to the other components needed to run some job as `:local/root`, and use `bb.edn` to unify the flow of these components. I will explain how we do this with a more involved monorepo: lasagna-pattern. To avoid confusion, the flybot-site is now just an example of how to use the pull pattern (that also happens to run flybot.sg in production)! (We dropped the React Native support, we were not using it.)

## bb.edn to the rescue
[lasagna-pattern](https://github.com/flybot-sg/lasagna-pattern) is a Clojure monorepo of currently seven components (`sync` and `kanban` are still in the making):

- `pattern`: the core pull-based pattern-matching DSL, a cross-platform `.cljc` library
- `collection`: a CRUD abstraction over any data source, another `.cljc` library
- `remote`: HTTP transport that carries patterns over the wire, `.cljc` with a JVM-only client
- `sync`: pattern subscriptions, deltas and offline-capable replicas, another `.cljc` library
- `examples/flybot-site`: the full-stack [flybot.sg](https://www.flybot.sg) site, a ClojureScript frontend on a JVM backend
- `examples/pull-playground`: the SPA at [pattern.flybot.sg](https://pattern.flybot.sg) for learning pull patterns
- `examples/kanban`: project boards built on `sync`, live and offline

```
lasagna-pattern/
├── bb.edn              # Root task runner
├── pattern/
│   ├── deps.edn        # Own deps, own aliases
│   └── bb.edn          # Override: dev
├── collection/
│   ├── deps.edn
│   └── bb.edn          # Override: test runs RCT only
├── remote/
│   ├── deps.edn
│   └── bb.edn          # Adds: cljs-test
├── sync/
│   ├── deps.edn
│   └── bb.edn          # Adds: cljs-test
└── examples/
    ├── flybot-site/
    │   ├── deps.edn
    │   ├── bb.edn      # Own tasks: dev, test, serve, watch, deploy
    │   └── .env
    ├── pull-playground/
    │   ├── deps.edn
    │   └── bb.edn
    └── kanban/
        ├── deps.edn
        └── bb.edn
```

Nothing new here, we just have our components in one repo and each has its own `deps.edn` that may refer to other components via `:local/root`, such as the flybot-site for instance:

```clojure
;; examples/flybot-site/deps.edn
{:paths ["src" "resources"]
 :deps  {org.clojure/clojure          {:mvn/version "1.12.4"}
         sg.flybot/lasagna-pattern    {:local/root "../../pattern"}
         sg.flybot/lasagna-collection {:local/root "../../collection"}
         sg.flybot/lasagna-remote     {:local/root "../../remote"}
         ...}
 ...}
```

We also see the `bb.edn` files that will somehow allow us to run everything.

The root-level `bb.edn` approach was [Robert Luo](https://github.com/robertluo)'s idea.

I extended it with the two-layer delegation I will explain below, made possible by a uniform alias convention.

## Auto-discovery

Instead of having the `bb.edn` listing flat commands for each component (like my example for my old website repo), we make generic commands that accept the component as an argument, so we do not need to repeat commands, and each component only defines in its own `bb.edn` what differs from the root.

The root `bb.edn` finds components by scanning for directories that contain a `deps.edn`, both at the top level and one level down under `examples/`:

```clojure
-components
{:task (vec (concat
              ;; Top-level: pattern/, collection/, remote/, sync/
              (for [dir (fs/list-dir ".")
                    :let [dir-name (str (fs/file-name dir))]
                    :when (and (fs/directory? dir)
                               (not (str/starts-with? dir-name "."))
                               (not= dir-name "examples")
                               (fs/exists? (fs/file dir "deps.edn")))]
                dir-name)
              ;; Nested: examples/flybot-site/, examples/pull-playground/, examples/kanban/
              (when (fs/exists? "examples")
                (for [dir (fs/list-dir "examples")
                      :let [path (str "examples/" (fs/file-name dir))]
                      :when (and (fs/directory? dir)
                                 (fs/exists? (fs/file path "deps.edn")))]
                  path))))}
```

That gives us the live list:

```bash
$ bb list
collection
pattern
sync
remote
examples/pull-playground
examples/flybot-site
examples/kanban
```


## Two-layer task delegation
The simple case is when a command works as is for a component.

If you run `bb test pattern`, it will just run the Clojure kaocha command in the `pattern` component: `(clojure {:dir "pattern"} "-M:dev:kaocha")`.

For that to work, every component names its aliases the same way: `:dev` for the dev deps, `:kaocha` for the test runner, `:rct` for RCT.

However, let's say a component does not use `kaocha` as its test runner, like `collection`. Well, we cannot use that, so `collection` will define its own bb `test` task in its own `bb.edn`, and the root `bb.edn` will delegate to it. In other words, running `bb test collection` actually detects that `collection` has its own bb `test` task, and just `cd`s into `collection` and runs `bb test` in there.

Here is the code:

```clojure
test
{:doc "Run tests (kaocha): bb test [component]"
 :depends [-components -comp-task?]
 :task (let [target (first *command-line-args*)
             components (if target [target] -components)]
         (doseq [c components]
           (println (str "\n=== " c " ==="))
           (if (-comp-task? c "test")
             (shell {:dir c} "bb" "test")
             (clojure {:dir c} "-M:dev:kaocha"))))}
```

And to detect if a bb task exists in the component, `-comp-task?` actually lists the bb tasks of the component and checks whether the corresponding task exists or not:

```clojure
-comp-task?
  {:task (fn [dir task]
           (let [{:keys [out]} (shell {:dir dir :out :string :continue true} "bb" "tasks")
                 pattern (re-pattern (str "^" task "\\s"))]
             (some (fn [line] (re-find pattern line)) (str/split-lines out))))}
```

Finally, if we want to run the same task in all components, you just run it without a component param, like `bb test`. That is very convenient for CI notably.

So we saw the case where the bb task from the root `bb.edn` works as is on the component, and the case where it delegates to the component's own bb task. One more case is a component that needs a lot of its own tasks, and that is what the flybot-site does for instance. It's a web app that needs more than kaocha tests or a JVM nREPL. It needs npm packages, a shadow-cljs REPL, a release build to serve, a container image to deploy. All of that lives in its own `bb.edn` (trimmed here):

```clojure
;; examples/flybot-site/bb.edn
{:tasks
 {dev    {:doc     "Start nREPL for development"
          :depends [install]
          :task    (clojure {:env (current-env)}
                            "-M:dev:cljs -m nrepl.cmdline --middleware \"[shadow.cljs.devtools.server.nrepl/middleware,cider.nrepl/cider-middleware]\"")}
  serve  {:doc     "Build and serve release frontend on port 3000"
          :depends [install]
          :task    ...}
  watch  {:doc     "Start shadow-cljs watch (alternative to REPL-based workflow)"
          :depends [install]
          :task    (shell "npx shadow-cljs -A:dev:cljs watch app")}
  deploy {:doc     "Build and push container image to ECR"
          :depends [clean install]
          :task    (do (clojure "-M:cljs -m shadow.cljs.devtools.cli release app")
                       (clojure "-T:jib build"))}
  ...}}
```

The root still knows `dev`, `serve` and `deploy` by name, so `bb dev examples/flybot-site` or `bb serve examples/flybot-site` work from the root like any other task. Also, before running `dev`, the root loads the component's `.env`, so the REPL starts with the app's environment already set. Only the tasks the root does not know, like `watch`, need you to `cd` into the component and run them there.


## How to "deploy"
"deploy" means different things for the different components. For the core components `pattern`, `collection` and `remote` (and soon `sync`) it means to publish to Clojars, so the default `bb deploy` at the root does that. However, for the examples like the pull-playground and the flybot-site, deploy means deploying to AWS, so these components redefine `deploy` in their own `bb.edn`. So it is the same delegation pattern as for `test`, which I explained above.

But how to handle deps? `remote` depends on `pattern` and `collection`. So do we pin their Clojars versions in `remote/deps.edn`? But if I update `pattern`, it means I need to deploy it to Clojars first, and only then can I pin the new version in `remote/deps.edn` and start working on integrating the new `pattern` feature in `remote`? That is the same waste of time as having microservices! Since we have all components conveniently sitting in the same repo, and `deps.edn` allows us to depend on local deps, we just override the pinned versions with the local ones during development:

```clojure
;; remote/deps.edn
{:deps    {sg.flybot/lasagna-pattern    {:mvn/version "0.1.4"}
           sg.flybot/lasagna-collection {:mvn/version "0.1.5"}
           ...}
 :aliases {:dev {:override-deps {sg.flybot/lasagna-pattern    {:local/root "../pattern"}
                                 sg.flybot/lasagna-collection {:local/root "../collection"}}
                 ...}}}
```

The pinned versions are the ones that end up in the published `remote` jar, because `build.clj` builds it from `deps.edn` without any alias. The `:override-deps` only kicks in with the `:dev` alias, which all our dev and test commands use.

The only thing we need to be careful about is that, once we are ready to redeploy `remote` with some new `pattern` or `collection` features, we just need to be sure that `pattern` and `collection` have been bumped and deployed prior to that, and that their pinned versions in `remote/deps.edn` are bumped too. That is it!

## Wrapping up
That setup only relies on tools.deps and Babashka, and I think it works very well for a repo the size of `lasagna-pattern`. Adding a component is easy, you just have to follow the alias convention and add the tasks that are specific to this component alone.