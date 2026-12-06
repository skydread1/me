---
description: Loic Blanchard, Staff Software Engineer at Flybot. His role, his principles and his work since 2020.
generated-by: Claude Code
generated-from: Loic's notes and articles
date: 2026-12-06
---

## Who

Loic Blanchard is a Staff Software Engineer at [Flybot](https://www.flybot.sg) in Singapore. He leads a team of three engineers and has onboarded every engineer who joined it. Flybot's CEO, [Robert Luo](https://github.com/robertluo), sets the technical direction. Loic turns that direction into working systems.

He is Flybot's technical point of contact for MAGIC and Rama, and with the engineers of Golden Island, Flybot's client in China.

Master's in Computer Science from [CPE Lyon](https://www.cpe.fr/en/).

## Principles

- "Simplicity is the key to good software. Avoid complexity as much as possible."
- "AI is the most exciting tool I have had in my software journey. It should create deterministic tools, not be the tool."
- "Anyone can suggest a good design. I am always open to discuss it with my colleagues."

## Timeline

- **2017-2019**: internships. A year as a developer at Electriduct in the US, then six months at Bosch in Singapore, automating AWS infrastructure.
- **2020**: joined Flybot. Card game engines in Clojure, on one shared `Game` protocol. In October, first contact with [Ramsey Nasser](https://nas.sr/about/), the author of [MAGIC](https://www.loicb.dev/tags/magic), to get it working for those games.
- **2021**: [Meta-game](https://www.loicb.dev/tags/meta-game) adds rounds, scoring and tournaments to any game on that protocol. A Monte Carlo Tree Search AI plays those games. Work on MAGIC with Ramsey: CI for the compiler and iOS builds in Unity.
- **2022**: the [flybot.sg](https://www.flybot.sg) website, from a JavaScript prototype to a full-stack Clojure app. NuGet packaging for MAGIC, and two rounds of MAGIC improvements with Ramsey.
- **2023**: the client's Big Two game runs on MAGIC in Unity, on both Mono and IL2CPP. He starts to lead the technical interviews and hiring for the Singapore team.
- **2024**: a [Rama](https://redplanetlabs.com/) analytics stack for the client's gaming stats, as an alternative to Apache Druid. It went live.
- **2025**: [Hibou](https://www.loicb.dev/tags/hibou) makes that stack generic. One EDN config generates the Rama module, the API schemas and the UI forms.
- **2026**: the team moves to an AI-driven workflow. Flybot takes over MAGIC: six repositories merged into one, eight releases in one month, and each release tested against more than 30 real libraries. [Lasagna Pattern](https://www.loicb.dev/tags/lasagna-pattern) becomes production-ready, with its core libraries on Clojars.

## How he works

- He keeps project and team management simple, on Extreme Programming principles. An issue states a problem, and a small pull request fixes it. He avoids heavy project management tools.
- He tries new AI workflows and shares the ones that make the team faster. Claude Code plugins hold the team's conventions, so every session follows them.
- AI writes much of the code. The team designs it, reviews it and keeps control of the code base.
- He writes down what the team learns: internal articles for the team and the client, and the public articles on this site.