# Wally

A private expense tracker for Android, made for Sri Lanka. Wally reads the SMS alerts your bank already sends you and shows where your money goes. Everything stays on your phone.

- **Automatic.** Card payments appear as soon as the bank's SMS arrives. Past messages are imported the first time you open it.
- **Private.** No account, no server, no analytics. Wally goes online only for new versions and exchange rates, and you can turn both off.
- **Learns your vendors.** Change a vendor's category once and it applies to all their payments.
- **Shows what's left to spend.** Add your income and a saving goal, set limits per category, and start your month on payday.
- **Shows trends.** See 12 months at a glance, and which vendor is behind a change.
- **Points out odd payments.** Possible double charges, price rises and unusually large payments.
- **Finds monthly payments.** Subscriptions and regular bills are listed for you, and you can add your own.
- **Converts foreign payments.** Estimated in rupees at the rate on the day you paid.
- **Updates itself.** New releases install over the old version and keep your data.

<p>
  <img src="docs/screenshots/home.jpg" width="240" alt="Home screen with what's left to spend, a category limit and monthly payments">
  <img src="docs/screenshots/transactions.jpg" width="240" alt="List of transactions grouped by day">
  <img src="docs/screenshots/trends.jpg" width="240" alt="Trends screen with 12 months of spending and what changed">
  <img src="docs/screenshots/budget.jpg" width="240" alt="Budget screen with income, saving goal and limits">
  <img src="docs/screenshots/monthly.jpg" width="240" alt="Monthly payments, with the next date for each">
</p>

Works with **Commercial Bank of Ceylon** (COMBANK). Other banks can be added, see below.

## Install

1. Download the APK from [Releases](https://github.com/SayuruRehan/wally/releases/latest) and open it.
2. Open Wally and tap **Allow SMS access**.
3. If Android blocks it, open Wally's app info, tap **⋮**, then **Allow restricted settings**, and try again. Android does this for apps from outside the Play Store.

Needs Android 8.0 or newer.

## Privacy

- Transactions are kept in the app's private storage. The text of an SMS isn't saved, except for messages Wally couldn't read, until you deal with them.
- Android's cloud backup is off for Wally. To move phones, use **Settings > Save backup**. The file isn't encrypted.
- All networking goes through [`Http.kt`](app/src/main/kotlin/io/github/sayururehan/wally/net/Http.kt), which allows two services. The build fails if networking code appears anywhere else.
  - **GitHub**, to look for new versions.
  - **jsDelivr**, for a public table of exchange rates. The request holds the date of a foreign payment and nothing else: no amount, currency or vendor. Turn it off in **Settings > Foreign payments**.

## What counts as spending

Purchases, transfers out and cash withdrawals. Refunds are taken off. Declined payments and money coming in don't count.

An online transfer is recorded from the approval code the bank sends, because that is the only message seen for it so far. If you cancel a transfer after getting the code, delete it in Wally.

Foreign payments are estimates: that day's market rate from [exchange-api](https://github.com/fawazahmed0/exchange-api), plus a percentage for your bank's charge, 3.5% unless you change it. To correct one, type in the amount from your statement.

Buy-now-pay-later payments show the provider, such as Mintpay, if that's the name in the bank's SMS.

## Build it

Open the folder in Android Studio, or run `./gradlew :app:assembleDebug`. `./gradlew :core:test` runs the parser tests and needs no phone.

## Add a bank or message format

Message formats live in [`core`](core/src/main/kotlin/io/github/sayururehan/wally/core). For another bank, implement `BankParser` and add it to `Banks`. Include tests, and **change every name, number and amount** in sample messages before you share them.

## Releasing

**Once only**, on your own computer, make the key that signs every release:

```sh
bash scripts/create-signing-key.sh
```

It only needs Git (on Windows, run it in Git Bash). **Back up the folder it makes.** Android only accepts updates signed with the same key.

**For each release:**

1. Raise the number in `version.txt` and describe the changes at the top of `CHANGELOG.md`.
2. On GitHub, open **Actions > Release > Run workflow**.

GitHub builds, signs and publishes the APK. Installed apps offer it within a day, or straight away with **Settings > Check now**.

## Licence

[MIT](LICENSE)
