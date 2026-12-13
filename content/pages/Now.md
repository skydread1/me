## MAGIC

I currently focus on the [MAGIC](https://github.com/flybot-sg/magic) compiler, which turns Clojure into .NET at build time, so the same Clojure libraries run on the JVM server and in Unity, iOS included. From release 0.3.0 to 0.13.0, I completed its Clojure 1.10 standard library, made it follow the ClojureCLR conventions, and fixed many differences from JVM Clojure. We have made great progress recently with my colleague [Parth](https://github.com/parth-io): in the latest release, 0.14.0, the Unity Editor can hot-reload Clojure on MAGIC, the same compiler that builds the game for every platform. I am now focusing on running [jank's test suite](https://github.com/jank-lang/clojure-test-suite) on MAGIC, then on Clojure 1.11 support. Eventually, I want to add a REPL to the Unity Editor and move MAGIC from Mono to CoreCLR. The MAGIC compiler is actively used by our client, [Golden Island](https://www.80166.com/).

## Hibou

The other project I focus on is an analytics platform called Hibou, done with [Rama](https://redplanetlabs.com/). It is currently working in prod and actively used by the same client. It reads 40 Kafka topics of the client's platform into 16 stores, and the game store alone receives about 7 million rows a day. It is meant to replace our client's Apache Druid setup, and we use our own "block PState" strategy to run OLAP queries on Rama. I am working on this with my colleague [Andrean](https://github.com/chickendreanso).

## Lasagna Pattern

[Lasagna Pattern](https://github.com/flybot-sg/lasagna-pattern) is a set of Clojure libraries that replace REST routes and controller functions with one pull-based API: the client sends an EDN pattern that describes the data it wants. It runs the [flybot.sg](https://www.flybot.sg) website, and you can try the patterns at [pattern.flybot.sg](https://pattern.flybot.sg).

I am currently preparing a release with [Robert Luo](https://github.com/robertluo): a new component, `sync`, and an example app, `kanban`, to show its features.

## Background

I am a Staff Software Engineer at [Flybot](https://www.flybot.sg) in Singapore. I lead a team of three engineers and have onboarded every engineer who joined it. Flybot's CEO, [Robert Luo](https://github.com/robertluo), sets the technical direction, and I turn that direction into working systems.

I am Flybot's technical point of contact for MAGIC and Rama, and with the engineers of Golden Island, Flybot's client in China.

Master's in Computer Science from [CPE Lyon](https://www.cpe.fr/en/).