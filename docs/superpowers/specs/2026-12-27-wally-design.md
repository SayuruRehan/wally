# Wally: design

**Why.** Card spending in Sri Lanka already arrives as bank SMS. Existing trackers are paid or ask people to trust a company with that data. Wally does the job on the phone, free and open source.

**Goals.** Read Commercial Bank SMS (live and past), find the vendor, categorise, show spending in LKR, install updates from GitHub Releases without losing data, stay small.

**Not goals.** Accounts, servers, sync, analytics, Play Store, monetisation, iPhone.

**It has failed if** any SMS or transaction data leaves the phone, a purchase OTP or declined payment is counted as spending, or an update loses data.

## Approaches
- **Build on Salli (Apache 2.0):** quickest, but someone else's structure. Not chosen.
- **From scratch, native Kotlin + Compose (chosen):** direct access to SMS and the package installer, and a small APK.
- **From scratch, Flutter or React Native:** bigger APK, and SMS and self-update would still need native code.

## How it behaves
- `core` (plain Kotlin, no Android): SMS parsing, vendor clean-up, categories, totals. `app`: storage, SMS access, screens, updater.
- A message from a known bank sender is read as a transaction, ignored (OTP, advert), or kept in **Review** if it mentions an amount but can't be read. Review is retried whenever the app opens, so parser fixes apply to old messages.
- Live SMS and the inbox scan can both see one message. A fingerprint of sender + text, within two minutes, stops duplicates. Fingerprints outlive deletion, so deleted entries don't return.
- Purchases, transfers out and cash withdrawals count as spending. Refunds subtract. Declined payments and money in don't count. Any entry can be excluded, and cash withdrawals can be switched off as a group.
- Foreign purchases keep their own currency. Their LKR value is an estimate (that day's market rate plus the bank's percentage) until the user types the real one, and is stored as an estimate.
- An online transfer is read from its approval code, by the user's choice, because no later message is known. A repeated code or a following debit notice doesn't add a second entry.
- Monthly payments are worked out from history on the fly. Only the user's own additions and removals are stored.
- Changing a vendor's category applies to its past and future transactions.
- Only the transaction is saved, not the SMS text. The exception is messages waiting in Review.
- Android cloud backup is off. Backup is one file of everything, encrypted with a key made from the user's password (see `SealedFile`). Only that key is stored, so weekly backups can run without asking. Plain JSON is still possible and old plain backups still open.
- Weekly backups run when the app opens or a bank SMS arrives, if the last one is a week old. Without either there is nothing new to save, so no timer or boot permission is needed. The newest 4 stay, and nothing else in the folder is touched. A failure is shown on Home and tried again.
- Restoring replaces everything, after reading the whole file, and can be undone right away.
- `Http.kt` is the only networking code, limited to GitHub and jsDelivr. The rate request carries only a date. The updater checks at most daily, when the app is opened, and can be turned off.
- Android accepts an update only if it is signed with the same key as the installed app.
- The user's month starts on a day they set (1 to 31, or the last day of shorter months) and is stored under the calendar month it starts in. All totals, comparisons, limits and budgets follow it.
- Left to spend = income - saving goal - spent - monthly payments still due before the month ends. Income and goals are stored with the month they start from, so changing one doesn't rewrite the past. Deposits are only offered as a suggestion for income, because some are the user's own money.
- Limits warn once at 80% and once at 100% per month. The check runs when an SMS arrives. Nothing is announced for what the user sees while the app is open.
- Trends compare a finished month with the average of up to three full months before it. The running month and a partly known first month are shown but never compared or averaged.
- Payment alerts are worked out on the fly for the last two weeks. Only the ids of alerts already announced or marked as fine are stored.
- Two SMS with the same text within two minutes are separate charges only if the inbox shows different sending times. The same sending time means one SMS delivered twice.
- Banks are identified by the SMS sender's name, compared by letters and digits only. Each bank has its own reader. Formats known only from descriptions are marked as needing testing, in the app and the README.
- One payment can bring several messages. `Matching` joins a debit without a payee to the confirmation that names it, allowing up to Rs 100 of fee between them.
- Money that leaves one of the user's accounts and arrives in another within 15 minutes, with up to Rs 100 less, is excluded on both sides.
- When an update adds a bank, the whole inbox is read once for that bank's senders only.
- A payment stores its category's id, never the name. Built-in ids are fixed. The `category` table holds only what the user changed or added. Cash, Transfers, Money in and Other can be renamed but not hidden, because Wally fills them itself. New payments for a hidden category go to Other.
- A selection of categories is a set, and an empty set means all.
- A payment may be a credit card bill if its payee's name says so, or if a card received the same amount within 4 days. The user is asked once per payee, or once per payment if the bank doesn't name the payee. Money received on a card is never income.
- The lock uses Android's own check and covers the app when it starts and after a minute away. It hides the screen, not the database. If the phone has no screen lock any more, Wally opens and the setting turns itself off.
- The look and the rules for interaction are in `docs/design-system.md`.
- Android withholds an SMS with an approval code from most apps for 3 hours, and doesn't announce it afterwards. This was confirmed with a ComBank transfer on a real phone. Wally doesn't try to get round it. A job looks at the inbox every 15 minutes, the shortest interval Android allows, and an open Wally looks every minute.
- A transfer is nameless if the bank gave no payee or only an account number. A name typed for the first kind belongs to that transfer alone. For an account number it becomes a rule, so later transfers get it too. Suggestions come from earlier names: same amount first, then a similar amount, then the most frequent.
- Names typed by the user are never cleaned up by a later version.
- Transfers to a known payee can be monthly payments. They need three in a row, like most vendors, unless their category usually bills monthly.
- Bills are announced once, up to 2 days ahead, between 8:00 and 22:00. The summary of a month is announced once, in the first 10 days after it.
- The widget shows no amounts while the lock is on, unless the user allows it. Tapping it asks them.

## Shared expenses

- Friends never need Wally, so sharing is one-way: the user keeps the group, and friends get a picture, a link or a text. Nothing syncs.
- A link carries the whole group after the `#`, packed with deflate and base64url. `Statement.kt` writes it and `docs/split/split.js` reads it, and CI checks one against the other. Links stay under 4,000 characters by leaving out the oldest expenses, never the totals or debts.
- The page unpacks the data itself, because older iPhones can't. It adds names as plain text only, and its policy blocks every connection.
- Amounts are rupees in whole cents. What doesn't divide goes to whoever was rounded down the most, and always adds up.
- Debts are the fewest payments a simple method finds: equal amounts first, then the largest debt to the largest credit. A group can turn this off and settle only between people who shared an expense.
- `Txn.shareMinor` is the user's own part. If they paid, the payment stands with its full amount and counts for the part. If a friend paid, Wally adds an entry with the part. A settlement linked to a transfer or deposit is left out on both sides.
- If the user paid, a bank payment of the same amount within 7 days is offered, and the nearest is chosen unless they say otherwise.
- An entry that Wally added for a shared expense is changed in the group, not in Payments. Deleting a group leaves the payments as they are.
