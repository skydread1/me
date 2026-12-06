---
tags:
  - dotfiles
  - security
  - macos
  - cli
  - git
date: 2026-05-12
rss-feeds:
  - all
---

## TLDR

My macOS environment lives in a git repo managed by [chezmoi](https://www.chezmoi.io/), with secrets encrypted at rest using [age](https://github.com/FiloSottile/age). Bootstrapping a new machine is one script and one manual step: restoring the age key. I started with the Bitwarden CLI feeding chezmoi's secret templates, then migrated to age. The April 2026 Bitwarden CLI supply chain attack on npm landed after that migration.

## Why a dotfiles repo

Setting up a new Mac by hand takes a day, and you always forget something: the shell config, the git identity, the AWS credentials, the SSH keys, the Homebrew packages. Worse, without a single source of truth the config **drifts** between machines, and you only notice when a command works on one laptop and fails on the other.

The classic fix is a dotfiles repo, a git repo holding your config files. The simplest version is a folder of symlinks:

```bash
ln -sf ~/dotfiles/.zshrc ~/.zshrc
```

That works until you need secrets. My `~/.aws/credentials` and SSH keys are part of my environment too, so either they stay out of git and I rebuild them by hand on every machine, or I pick a tool that encrypts them in place.

The popular options, from the simplest to the most complete:

- **[GNU Stow](https://www.gnu.org/software/stow/)** is a symlink farm manager. It reads a directory of config files and creates, for each one, a symlink at the matching path in `$HOME`. In other words, it automates the `ln -sf` above, and it knows nothing about secrets.
- **A bare git repo** removes the symlinks altogether. The repository data sits in a side directory such as `~/.cfg`, and its work tree is `$HOME` itself, so git tracks the config files where they already are. There is no extra tool, and no secret handling either.
- **[yadm](https://yadm.io/)** wraps that same idea in a command: `yadm add` and `yadm commit` are git commands against a repository whose work tree is `$HOME`. On top of that, it picks alternate versions of a file per OS or host, and `yadm encrypt` packs the files you list into one archive encrypted with GPG or OpenSSL.
- **[chezmoi](https://www.chezmoi.io/)** keeps the files in a separate source directory and copies them into `$HOME` when you run `chezmoi apply`. A source file can be a template, and it can be encrypted on its own with age or GPG, or filled from a password manager at apply time.
- **[Nix Home Manager](https://github.com/nix-community/home-manager)** describes the whole user environment, packages and dotfiles together, in the Nix language, then builds exactly that. Secrets go through add-ons such as [sops-nix](https://github.com/Mic92/sops-nix) or [agenix](https://github.com/ryantm/agenix).

I picked chezmoi for two reasons. It is **declarative**: the repo is the source of truth and `chezmoi apply` writes to `$HOME`, instead of `$HOME` being a pile of symlinks back into the repo. And it encrypts file by file, where yadm puts every secret into a single archive, so a git diff still shows which secret changed. Nix Home Manager goes further, since it manages the packages too, but it means adopting Nix for everything, which is overkill for one laptop. chezmoi is the middle ground: one tool for the files, the templates and the encryption.

## Layout

The git repo is the chezmoi **source directory**. chezmoi finds it through the `sourceDir` setting in `~/.config/chezmoi/chezmoi.toml`, which points at the checkout (`~/dotfiles` in the examples below).

```
dotfiles/                               (git repo = chezmoi source)
├── .chezmoiignore                      Repo files chezmoi must not deploy
├── Brewfile                            Homebrew packages manifest
├── bin/                                Bootstrap script
├── dot_zshrc                           Deployed as ~/.zshrc
├── dot_gitconfig                       Deployed as ~/.gitconfig
├── dot_aws/
│   ├── config                          Plain AWS config
│   └── encrypted_credentials.age       Encrypted AWS keys
├── encrypted_dot_tokens.sh.age         Encrypted API tokens
├── private_dot_ssh/                    SSH keys and config, age-encrypted
└── private_Library/                    VSCode settings and snippets
```

The naming is chezmoi's convention. Filename prefixes drive behaviour at apply time:

- `dot_` becomes a leading dot in the destination (`dot_zshrc` becomes `~/.zshrc`)
- `private_` removes group and world permissions on apply (files land as `0600`)
- `encrypted_` triggers age decryption on apply
- `executable_` marks the file executable on apply

Prefixes compose, so `private_dot_ssh/encrypted_private_git-signing.age` deploys as `~/.ssh/git-signing`, decrypted, owner-only. The age private key lives outside the repo, at `~/.config/chezmoi/key.txt` in these examples, and is never committed.

## How age encryption fits in

`age` is public-key file encryption with none of GPG's ceremony: no keyring, no config file, no trust settings. Two commands cover everything here: `age` encrypts and decrypts, and `age-keygen` generates keys. An **identity** is the file holding your private key, and a **recipient** is a public key that can encrypt to it.

Generating the key pair is a one-time step:

```bash
age-keygen -pq -o ~/.config/chezmoi/key.txt
# Public key: age1pq1...
```

The `-pq` flag makes a **post-quantum** key, a hybrid of ML-KEM-768 and X25519. An encrypted file pushed to git can be copied today and attacked years later, when a quantum computer may break X25519 alone, so the hybrid is the right default for dotfiles. The only cost is size: the public key is almost 2,000 characters long instead of 62.

The recipient goes into `~/.config/chezmoi/chezmoi.toml`, next to the `sourceDir` setting:

```toml
sourceDir = "~/dotfiles"
encryption = "age"

[age]
  identity = "~/.config/chezmoi/key.txt"
  recipient = "age1pq1..."
```

After that, adding a secret file is one command:

```bash
chezmoi add --encrypt ~/.aws/credentials
```

chezmoi reads the file, encrypts it with the recipient public key, and stores it in the source directory as `dot_aws/encrypted_credentials.age`. The git repo only ever sees the encrypted blob.

## What to encrypt

Every file that holds a credential goes in encrypted. For example:

| Deployed to | Source in repo | Contents |
|-------------|----------------|----------|
| `~/.aws/credentials` | `dot_aws/encrypted_credentials.age` | AWS access keys |
| `~/.tokens.sh` | `encrypted_dot_tokens.sh.age` | API tokens, exported as environment variables |
| `~/.ssh/*` | `private_dot_ssh/encrypted_*.age` | SSH private keys and ssh config |

The diagram below shows what `chezmoi apply` does with each file on a machine that has the key. A thick arrow is a decryption with the age key, and the thin arrow is a plain copy. The dotted arrows are the last step, which happens at every shell start: `~/.zshrc` sources `~/.tokens.sh`, and that loads the tokens as environment variables.

```mermaid
flowchart LR
    subgraph repo["dotfiles repo"]
        s_aws["dot_aws/<br/>encrypted_credentials.age"]
        s_tok["encrypted_dot_tokens.sh.age"]
        s_ssh["private_dot_ssh/<br/>encrypted_*.age"]
        s_zsh["dot_zshrc"]
    end
    subgraph home["home directory"]
        aws["~/.aws/credentials"]
        tok["~/.tokens.sh"]
        ssh["~/.ssh/*"]
        zsh["~/.zshrc"]
    end
    s_aws == decrypt ==> aws
    s_tok == decrypt ==> tok
    s_ssh == decrypt ==> ssh
    s_zsh -- copy --> zsh
    shell["shell session<br/>tokens as environment variables"]
    zsh -. "runs at shell start" .-> shell
    tok -. "sourced by ~/.zshrc" .-> shell
```

The age key sits on disk, protected the same way an SSH key is: file permissions plus FileVault. age also supports passphrase-protecting the key, the same option `ssh-keygen` gives you.

### Editing a secret, end to end

Day to day, I never touch the `.age` blobs directly. Say I want to add an export to `~/.tokens.sh`. One command drives the whole round trip:

```bash
chezmoi edit --apply ~/.tokens.sh
```

The sequence below shows what happens behind that command: chezmoi decrypts the blob into a temporary copy, opens it in the editor, re-encrypts it into the source directory when I close the editor, and writes the new plaintext to my home directory. Git only ever sees the new encrypted blob.

```mermaid
sequenceDiagram
    actor me as Me
    participant cz as chezmoi
    participant src as dotfiles repo
    participant home as home directory

    me->>cz: chezmoi edit --apply ~/.tokens.sh
    cz->>src: read encrypted_dot_tokens.sh.age
    cz->>cz: decrypt with key.txt
    cz->>me: open decrypted copy in editor
    me->>cz: add the export, save and quit
    cz->>src: re-encrypt, write new .age blob
    cz->>home: write plaintext ~/.tokens.sh
    me->>src: git commit
```

For a plain file like `~/.zshrc`, the flow is the same minus the two crypto steps.

## Why I left the Bitwarden CLI behind

My first version of this setup had no `.age` files at all. chezmoi has first-class [Bitwarden](https://bitwarden.com/) support through the `bitwarden` and `bitwardenFields` template functions, and my old `dot_zshrc.tmpl` pulled every secret live from the vault at apply time:

```
# dot_zshrc.tmpl (old setup)
export GIT_EMAIL='{{ (bitwardenFields "item" "git").email.value }}'
export REGISTRY_PASSWORD='{{ (bitwarden "item" "registry").login.password }}'
```

It is a clean model in theory: the repo holds no secret, encrypted or not, and every `chezmoi apply` shells out to `bw get` to render the real values into `$HOME`. In practice I migrated off it for three reasons:

1. **Friction**. Every apply required an unlocked vault, so editing even a non-secret file meant `bw unlock` first.
2. **Credential exposure in the terminal**. To update dotfiles, you either have to type the master password into prompts all day, or export a long-lived `BW_SESSION` token that lands in shell history and process environments.
3. **Heavyweight**. The secrets I actually need are a handful of values that change rarely. Unlocking a full vault to read them on every apply is ridiculous.

`age` gave me a much smaller attack surface. The key is a file. If the disk is encrypted and the file is `0600`, it has the same security properties as `~/.ssh/id_ed25519`. If I lose the laptop, FileVault is the layer that matters.

| Threat | Bitwarden CLI | age (FileVault on) |
|--------|---------------|--------------------|
| Master password or session token leaked in terminal | Risk | Nothing to type |
| Stolen laptop (disk encrypted) | Safe | Safe |
| Malicious script reading files in `$HOME` | Reads the rendered secrets | Reads the deployed secrets and the age key |
| Supply chain compromise of the CLI | Yes (see below) | age is a small single-purpose binary |

### The April 2026 incident

The last row stopped being theoretical on April 22, 2026, when a malicious version `2026.4.0` of the `@bitwarden/cli` npm package was published:

```mermaid
timeline
    title Bitwarden CLI npm compromise (April 2026)
    Apr 22 - 21h57 UTC : Malicious 2026.4.0 published to npm
    Apr 22 - 23h30 UTC : Package deprecated after 93 minutes live
    Apr 23 : Clean 2026.4.1 released
```

The payload stole npm tokens, GitHub authentication tokens, SSH keys, and cloud credentials for AWS, Azure, and Google Cloud, then exfiltrated them by creating public GitHub repositories under the victim's own account. It could also use the stolen npm tokens to inject itself into other packages the victim could publish to. It described the repositories it created as "Shai-Hulud: The Third Coming", a reference to the earlier npm worm of that name.

The root cause was not Bitwarden's codebase. The attacker came through a [compromised GitHub Action](https://www.bleepingcomputer.com/news/security/bitwarden-cli-npm-package-compromised-to-steal-developer-credentials/) linked to the Checkmarx supply chain attack, and rode Bitwarden's release pipeline into npm. No vault data was affected; only the CLI distribution channel was hit.

Still, the blast radius of a tool that can read your entire secrets vault is exactly your entire secrets vault. A 93-minute window on a single package registry is enough for that to matter.

I still use Bitwarden as a password manager, and happily. What I dropped is the CLI in the apply path. The only secret that lives outside the repo now is the age key, and restoring it on a new machine is one manual copy.

## SSH key management

SSH keys are age-encrypted in `private_dot_ssh/` and deployed by `chezmoi apply` like everything else. The stricter alternative is one key per machine that never leaves it, so that a lost laptop means one key to revoke. I chose synced keys instead, because a new machine can then reach every host right after `chezmoi apply`. The price is that the age key now protects all of them.

Two conventions have served me well.

**Name keys by purpose, not by protocol or person.** `git-signing` is fine because it says what the key does. `staging-deploy` is fine. `bob_key` is not, because the key outlives the colleague's role, and generic names like `id_rsa` collide on machines with more than one identity. One hygiene rule on top: no IP addresses in filenames. They end up in git history and tie a key's identity to an ephemeral network location.

**Let `~/.ssh/config` be the documentation.** Instead of keeping a separate inventory note, each key is documented by its `Host` entry:

```
Host staging
  HostName staging.example.com
  User deploy
  IdentityFile ~/.ssh/staging-deploy
  IdentitiesOnly yes

Host github.com
  PreferredAuthentications publickey
  IdentityFile ~/.ssh/github
  IdentitiesOnly yes
```

`IdentitiesOnly yes` makes ssh offer only the key named in the entry, instead of trying every key the agent holds.

The benefit is twofold. First, `ssh staging` does the right thing without me thinking about which key or which user. Second, the config file is the source of truth for which keys exist and why, so there is no drift between an inventory note and the actual ssh config.

## New machine setup

The full bootstrap is one script and one manual step, shown in the diagram below:

```mermaid
flowchart TD
    bak["Key backup<br/>outside the repo"] -- "manual copy of age key" --> key["~/.config/chezmoi/key.txt"]
    key --> boot["bin/bootstrap.sh<br/>Xcode CLI, brew, chezmoi, age"]
    boot --> apply["chezmoi apply<br/>configs + decrypted secrets"]
    apply --> brew["brew bundle<br/>packages from the Brewfile"]
```

1. Restore the age key from its backup to `~/.config/chezmoi/key.txt`
2. Run `bin/bootstrap.sh`, which installs Xcode CLI, Homebrew, chezmoi, and age, then runs `chezmoi apply`
3. Run `brew bundle` to install the packages listed in the `Brewfile`

Step 1 is the only thing I cannot automate, by design: the age key is what every other step depends on, so it has to come from outside the repo. `bootstrap.sh` even enforces the order, stopping with instructions if the key is missing.

The payoff: a new Mac goes from unboxing to a fully configured environment in well under an hour. Secrets are encrypted at rest with no daemon, no vault unlock, and no master password prompt, `~/.ssh/config` is the canonical SSH inventory, and the rest is just file permissions and FileVault doing their job.