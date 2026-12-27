# Wally: design

**Why.** Card spending in Sri Lanka already arrives as bank SMS. Existing trackers are paid or ask people to trust a company with that data. Wally does the job on the phone, free and open source.

**Goals.** Read Commercial Bank SMS (live and past), find the vendor, categorise, show spending in LKR, install updates from GitHub Releases without losing data, stay small.

**Not goals.** Accounts, servers, sync, analytics, Play Store, monetisation, budgets, iPhone.

**It has failed if** any SMS or transaction data leaves the phone, an OTP or declined payment is counted as spending, or an update loses data.

## Approaches
- **Build on Salli (Apache 2.0):** quickest, but someone else's structure. Not chosen.
- **From scratch, native Kotlin + Compose (chosen):** direct access to SMS and the package installer, and a small APK.
- **From scratch, Flutter or React Native:** bigger APK, and SMS and self-update would still need native code.

## How it behaves
- `core` (plain Kotlin, no Android): SMS parsing, vendor clean-up, categories, totals. `app`: storage, SMS access, screens, updater.
- A message from a known bank sender is read as a transaction, ignored (OTP, advert), or kept in **Review** if it mentions an amount but can't be read. Review is retried whenever the app opens, so parser fixes apply to old messages.
- Live SMS and the inbox scan can both see one message. A fingerprint of sender + text, within two minutes, stops duplicates. Fingerprints outlive deletion, so deleted entries don't return.
- Purchases, transfers out and cash withdrawals count as spending. Refunds subtract. Declined payments and money in don't count. Any entry can be excluded, and cash withdrawals can be switched off as a group.
- Foreign purchases keep their own currency and stay out of LKR totals until an LKR value is known. No exchange-rate lookup.
- Changing a vendor's category applies to its past and future transactions.
- Only the transaction is saved, not the SMS text. The exception is messages waiting in Review.
- Android cloud backup is off. Backup is a JSON file the user saves themselves.
- `Updater.kt` is the only networking code, limited to GitHub hosts. It checks at most daily, when the app is opened, and can be turned off.
- Android accepts an update only if it is signed with the same key as the installed app.
