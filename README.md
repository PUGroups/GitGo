<div align="center">

<img src="docs/logo.png" width="140" alt="GitGoUp">

# GitGoUp

**From ZIP to GitHub, right from your phone.**

`Kotlin` · `Jetpack Compose` · `Android 8+` · `Arabic / English`

</div>

---

No computer and no Git commands: pick your files, choose a repository, and push.

## ✨ Features
- 🔄 **Smart update:** uploads only new and changed files and keeps history
- ➕ **Add only** or **force push** when needed
- 📂 **Files and folders:** upload them to any path, on their own or with a ZIP
- 🔖 **Tags:** send a tag on its own or with files, with or without a Release
- 🏷️ **Releases:** title, notes, draft and pre-release options
- 🗂️ **Browse the repository** and pick the destination folder
- 🖥️ **Actions terminal:** follow workflow runs and job logs, and list releases and tags
- 🔀 **Pull requests:** list, approve and merge
- ✏️ **Edit repository details:** About, website and topics
- ⭐ **Repository stats:** Readme, license, activity, stars, watch and forks
- ⬇️ **Download build artifacts**, delete workflow runs, releases and tags
- 🔁 **Re-run builds** and edit release titles and notes
- 🔔 **Build notifications** when GitHub Actions finishes
- ⭐ **Favorite repositories** for one-tap switching
- 🔍 **File diff** for modified files before pushing
- 📥 **Choose a download folder** for build artifacts and release files
- ⏯️ **Download manager:** progress in the header and notifications, stop, retry and open
- 🧯 **Failure log**: errors and yellow warnings of a workflow run with line numbers, ready to copy
- 🔐 **Export and import the connection** as a password encrypted file
- ✏️ **Code editor**: syntax colours, line numbers, word wrap, search and replace, and commit
- 📝 **Release notes preview**: see the Markdown as you write it
- ⬆️ **Background upload** with progress and result notifications, and upload again after a failure
- 📦 **Download a repository as ZIP** into any folder
- ⚡ **Faster downloads**: four connections, resume after a lost connection, speed shown, browser fallback
- 📄 **Duplicate names**: replace, rename or skip when a download or added file already exists
- 🗑️ **Delete a repository** after typing its full name (sign-in requests the `delete_repo` scope)
- 👀 **Preview** changes before pushing
- 📊 **Connected repository card**, progress bar and live console
- 📦 Create a new public or private repository
- 🔐 **Sign in** through GitHub's own page or with a token
- 💾 **Optional storage access** to pick any folder, including Download
- 🧹 Skips `.git`, `node_modules` and other junk files

## 🛠️ Setup

### 1. Create an OAuth App (once)
1. GitHub > Settings > Developer settings > OAuth Apps > New OAuth App
2. Name: GitGoUp. Homepage URL and Callback URL: your repository URL
3. Turn on **Enable Device Flow** and save
4. Copy the **Client ID** (no Client Secret is needed)

### 2. Add the Client ID
Set `OAUTH_CLIENT_ID` in `.github/workflows/build.yml` to your own Client ID.

### 3. Build
Push the project to `main`, then download `GitGoUp-apk` from the Actions tab.
Pushing a tag such as `v1.0.0` attaches the APK to that release.

### 4. Signing key
A fixed key is embedded in `.github/workflows/build.yml`, so updates install over the previous version.
⚠️ **Warning:** the key is public, so anyone can sign an APK with it. Only install APKs downloaded from this repository's releases.

Note: pushing files under `.github/workflows` needs a token with the `workflow` scope.

## ☕ Support the project

GitGoUp is free and open source. If it saves you time, a ⭐ on the repository helps a lot, and you can also buy me a coffee:

| Service | Method | Address or ID | QR |
|---|---|---|---|
| RedotPay | RedotPay ID | `1835444852` | <a href="app/src/main/res/drawable-nodpi/qr_redot_id.png">QR</a> |
| RedotPay | USDT on Tron (TRC20) | `TFnaGWKEeWD4hdv1XdWM3WghK7pAdvQg7h` | <a href="app/src/main/res/drawable-nodpi/qr_redot_trc20.png">QR</a> |
| RedotPay | USDT on Solana | `GmwAUcoYB8QZ14TUx6LaywZ6Z81ZjeZBs9k2VhXqovoU` | <a href="app/src/main/res/drawable-nodpi/qr_redot_sol.png">QR</a> |
| Binance | Binance UID | `842507616` | <a href="app/src/main/res/drawable-nodpi/qr_binance_pay.png">QR</a> |
| Binance | USDT on TON | `UQA02pjpMsdX6sHBt5XjocTp_EL5Km1V2bKJ-KUD1Rcz-g-J` | <a href="app/src/main/res/drawable-nodpi/qr_binance_ton.png">QR</a> |
| Binance | USDT on Solana | `6uk8Vx39RK7piSmfuskP7qRQ42LZytoAjfkkDrv747Gp` | <a href="app/src/main/res/drawable-nodpi/qr_binance_sol.png">QR</a> |

> ⚠️ Send **USDT only**, and only on the network shown. Money sent on the wrong network cannot be recovered. Compare the first and last characters after pasting.

🐞 Bug reports, ideas and pull requests are support too.

## 📄 Credits and license

Licensed under the [Apache License 2.0](LICENSE). You may use, modify and share the project if you include the license, keep the copyright notices and keep the attribution in [NOTICE](NOTICE).

Interface icons: [GitHub Octicons](https://github.com/primer/octicons) (MIT, see `docs/OCTICONS-LICENSE.txt`).

GitGoUp is an independent app, not affiliated with or endorsed by GitHub.
