# Wally

A private expense tracker for Android, made for Sri Lanka. Wally reads the SMS alerts your bank already sends you and shows where your money goes. Everything stays on your phone.

- **Automatic.** Card payments appear as soon as the bank's SMS arrives. You can add cash and income by hand. Past messages are imported the first time you open it.
- **Private.** No account, no server, no analytics. Wally goes online only for new versions and exchange rates, and you can turn both off.
- **Learns your vendors.** Change a vendor's category once and it applies to all their payments. Add your own categories, such as Rent or Pets.
- **Shows what's left to spend.** Add your income and a saving goal, set limits per category, and start your month on payday.
- **Shows trends.** See 12 months at a glance, for any mix of categories, and which vendor is behind a change.
- **Points out odd payments.** Possible double charges, price rises and unusually large payments.
- **Doesn't count card bills twice.** Wally spots credit card bills and asks once whether to leave them out.
- **Splits costs with friends.** Keep a group for a trip or a flat. Wally works out who pays whom, and your friends get it as a picture or a link. They don't need the app.
- **Names your transfers.** The bank doesn't always say who you paid. Say it once, and Wally suggests the same names next time.
- **Sums up each month.** What you spent and saved, what changed, and your biggest payments.
- **Finds monthly payments.** Subscriptions and regular bills are listed for you, and you can add your own.
- **Converts foreign payments.** Estimated in rupees at the rate on the day you paid.
- **Reminds you.** Before a bill is due, and when a category gets close to its limit. A widget shows what's left to spend.
- **Locks and backs up.** Open it with your fingerprint. Backups are encrypted with your password, and can run every week.
- **Updates itself.** New releases install over the old version and keep your data.

<p>
  <img src="docs/screenshots/home.jpg" width="240" alt="Home screen with what's left to spend, a category limit and monthly payments">
  <img src="docs/screenshots/transactions.jpg" width="240" alt="List of transactions grouped by day">
  <img src="docs/screenshots/split.jpg" width="240" alt="A group of shared expenses, with who pays whom">
  <img src="docs/screenshots/shared.jpg" width="240" alt="The picture friends get, with who pays whom and every expense">
  <img src="docs/screenshots/trends.jpg" width="240" alt="Trends screen with 12 months of spending for two chosen categories">
  <img src="docs/screenshots/budget.jpg" width="240" alt="Budget screen with income, saving goal and limits per category">
  <img src="docs/screenshots/monthly.jpg" width="240" alt="Monthly payments, with the next date for each">
  <img src="docs/screenshots/summary.jpg" width="240" alt="Summary of a month, with what went up and down">
  <img src="docs/screenshots/dark.jpg" width="240" alt="Home screen in the dark theme">
</p>

## Banks

| | Banks |
|---|---|
| Works | Commercial Bank, Bank of Ceylon, People's Bank, HNB, Seylan, Amana |
| Should work, needs testing | Sampath, DFCC, NDB, Nations Trust, Pan Asia, People's Bank credit cards |
| Not read yet, waits for you in the app | NSB, HSBC, Standard Chartered, Cargills Bank, CDB, Union Bank |

If a message is read wrongly, [open an issue](https://github.com/SayuruRehan/wally/issues) with its wording. **Change every name, number and amount first**, because issues are public.

## Install

1. Download the APK from [Releases](https://github.com/SayuruRehan/wally/releases/latest) and open it.
2. Open Wally and tap **Allow SMS access**.
3. If Android blocks it, open Wally's app info, tap **⋮**, then **Allow restricted settings**, and try again. Android does this for apps from outside the Play Store.

Needs Android 8.0 or newer.

## Privacy

- Transactions are kept in the app's private storage. The text of an SMS isn't saved, except for messages Wally couldn't read, until you deal with them.
- Android's cloud backup is off for Wally. To move phones, use **Settings > Backup**. The file is locked with your password (AES-256), unless you choose to save it without one. The password isn't stored, so nobody can reset it. The file's layout is described in [`SealedFile.kt`](core/src/main/kotlin/io/github/sayururehan/wally/core/SealedFile.kt), so you can open it without Wally too.
- Weekly backups go to the folder you pick and nowhere else. They are saved when you open Wally or a bank message arrives.
- A shared group leaves your phone only when you share it. A link holds the group itself, after the `#`, and browsers never send that part to a server. The [page](docs/split) that opens it can't contact anything. But anyone who gets the link can read the expenses, the names and your payment details, if you added them.
- With the lock on, Wally shows nothing until Android has checked your fingerprint, face or PIN. The data itself is protected by your phone's own encryption.
- All networking goes through [`Http.kt`](app/src/main/kotlin/io/github/sayururehan/wally/net/Http.kt), which allows these services. The build fails if networking code appears anywhere else.
  - **GitHub**, to look for new versions.
  - **GitHub Pages**, to check that the web page for shared groups is there when you share a link. Nothing about the group is sent.
  - **jsDelivr**, for a public table of exchange rates. The request holds the date of a foreign payment and nothing else: no amount, currency or vendor. Turn it off in **Settings > Foreign payments**.

## What counts as spending

Purchases, transfers out and cash withdrawals, with the bank's fee. Money that leaves one of your accounts and arrives in another within 15 minutes doesn't count. Refunds are taken off. Declined payments and money coming in don't count.

A ComBank transfer is recorded from its approval code, and gets its payee's name if a confirmation follows. If you cancel a transfer after getting the code, delete it in Wally.

Foreign payments are estimates: that day's market rate from [exchange-api](https://github.com/fawazahmed0/exchange-api), plus a percentage for your bank's charge, 3.5% unless you change it. To correct one, type in the amount from your statement.

Buy-now-pay-later payments show the provider, such as Mintpay, if that's the name in the bank's SMS.

A credit card bill repeats purchases that Wally has already counted from the card's own messages. If a payment looks like a card bill, Wally asks whether to leave it out and remembers your answer for that payee.

Of an expense you share with friends, only your part counts, whoever paid. Money that settles it doesn't count as spending or income if you say which payment it was.

## Build it

Open the folder in Android Studio, or run `./gradlew :app:assembleDebug`. `./gradlew :core:test` runs the parser tests and needs no phone.

## Add a bank or message format

Message formats live in [`core`](core/src/main/kotlin/io/github/sayururehan/wally/core). For another bank, extend `TextBank` in `Banks.kt` and add it to the list. Include tests, and **change every name, number and amount** in sample messages before you share them.

## Releasing

**Once only**, on your own computer, make the key that signs every release:

```sh
bash scripts/create-signing-key.sh
```

It only needs Git (on Windows, run it in Git Bash). **Back up the folder it makes.** Android only accepts updates signed with the same key.

Also once, so that links to shared groups open: **Settings > Pages > Deploy from a branch**, then `master` and `/docs`. A fork has its own address, so change `SPLIT_PAGE` in `app/build.gradle.kts`.

**For each release:**

1. Raise the number in `version.txt` and describe the changes at the top of `CHANGELOG.md`.
2. On GitHub, open **Actions > Release > Run workflow**.

GitHub builds, signs and publishes the APK. Installed apps offer it within a day, or straight away with **Settings > Check now**.

## Thanks

The message formats of banks other than ComBank, and some of ComBank's, were learned from [Salli](https://github.com/leadsgen-tech/salli) (Apache 2.0), another open-source expense tracker for Sri Lanka.

The design follows [these rules](docs/design-system.md), adapted from [Taste Skill](https://github.com/leonxlnx/taste-skill) (MIT). Icons are from [Lucide](https://lucide.dev) (ISC) and the font is [Hanken Grotesk](https://github.com/marcologous/hanken-grotesk) (OFL). Their licences are in the app under **Settings**.

## Licence

[MIT](LICENSE)
