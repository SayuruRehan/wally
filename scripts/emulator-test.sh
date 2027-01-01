#!/usr/bin/env bash
# Runs the app on an emulator with made-up bank messages. Used by CI.
set -Eeuo pipefail
trap 'echo "::error::Failed at line $LINENO" >&2; adb exec-out screencap -p > out/failure.png' ERR
APP=io.github.sayururehan.wally
mkdir -p out
FAILED=0 # Goes on after a failed check, to report as many as possible in one run.
fail() { echo "::error::$1"; FAILED=$((FAILED + 1)); }
VERSION=$(cat version.txt)
adb shell svc wifi disable; adb shell svc data disable # Nothing here may depend on the internet.

shot() { sleep 2; adb exec-out screencap -p > "out/$1.png"; }
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true; adb shell cat /sdcard/ui.xml; }
wait_for() {
  for _ in $(seq 20); do if screen | grep -qF "$1"; then return; fi; sleep 1; done
  echo "::error::Never saw on screen: $1"; screen | grep -oE 'text="[^"]+"' | head -40; adb logcat -d -t 100 '*:E' | grep -A12 FATAL || true; FAILED=$((FAILED + 1)); shot "failure-$FAILED"
}
scroll_to() { # Scrolls down from the top until the text is on screen.
  adb shell input swipe 500 600 500 1800 150; adb shell input swipe 500 600 500 1800 150; sleep 1
  for _ in $(seq 12); do if screen | grep -qF "$1"; then sleep 1; return; fi; adb shell input swipe 500 1500 500 900 400; done
  wait_for "$1"
}
tap() { # The exact text or description, or else part of a text. PICK=head takes the first match instead of the last.
  local all b; all=$(screen | tr '>' '\n')
  b=$( (grep -F -e "text=\"$1\"" -e "content-desc=\"$1\"" <<< "$all" || grep -E "text=\"[^\"]*$1" <<< "$all") | ${PICK:-tail} -1 | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | tr '\n' ' ') || true
  if [ -z "$b" ]; then echo "::error::Nothing to tap: $1"; FAILED=$((FAILED + 1)); shot "failure-$FAILED"; return; fi
  # shellcheck disable=SC2086
  set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 1
}
top() { for _ in 1 2 3 4; do adb shell input swipe 500 700 500 2000 120; done; sleep 1; }
type_in() { tap "$1"; adb shell input text "$2"; sleep 1; }
gone() { if screen | grep -qF "$1"; then echo "::error::Still on screen: $1"; FAILED=$((FAILED + 1)); shot "failure-$FAILED"; fi; }
sms() { # days ago, body
  local ms=$(( ($(date +%s) - $1 * 86400) * 1000 ))
echo "INSERT INTO sms(address,date,date_sent,read,type,body) VALUES('${FROM:-COMBANK}',$ms,$ms,1,1,'$2');"
}

echo "== Parser tests on Android's own regex engine"
adb install out/wally-test.apk
adb install out/tests.apk
adb shell am instrument -w -e notClass $APP.SelfUpdateTest $APP.debug.test/androidx.test.runner.AndroidJUnitRunner | tee out/instrumented.txt | tail -5
grep -q '^OK (' out/instrumented.txt

echo "== The app installs an update over itself"
version() { adb shell dumpsys package $APP.debug | grep -m1 versionName | tr -d ' \r'; }
version; adb shell appops set $APP.debug REQUEST_INSTALL_PACKAGES allow
adb shell run-as $APP.debug sh -c "'mkdir -p files && echo kept > files/marker'"
adb push out/new-debug.apk /data/local/tmp/newer.apk
adb shell "cat /data/local/tmp/newer.apk | run-as $APP.debug sh -c 'mkdir -p cache && cat > cache/newer.apk'"
adb shell am instrument -w -e class $APP.SelfUpdateTest $APP.debug.test/androidx.test.runner.AndroidJUnitRunner > out/selfupdate.txt 2>&1 &
sleep 8; shot 8-update-prompt
for LABEL in UPDATE Update; do
  if screen | grep -q "text=\"$LABEL\""; then echo "Android asked for confirmation"; tap $LABEL; break; fi
done
for _ in $(seq 20); do [ "$(version)" = versionName=99.0.0 ] && break; sleep 1; done
version; cat out/selfupdate.txt
test "$(version)" = versionName=99.0.0
test "$(adb shell run-as $APP.debug cat files/marker | tr -d '\r')" = kept
adb uninstall $APP.debug

echo "== Put messages in the inbox"
adb root; adb wait-for-device; sleep 3
D() { TZ=Asia/Colombo date -d "$1 days ago" +%d/%m/%y; }
{
  p() { sms "$1" "Dear Cardholder, Purchase at $2 for $3 on $(D "$1") 06:15 AM has been authorised on your debit card ending #1234."; }
  p 0 "UBER   *EATS COLOMBO LK" "LKR 2,150.00"
  p 0 "PICKME COLOMBO LK" "LKR 640.00"
  p 1 "KEELLS SUPER NUGEGODA LK" "LKR 8,420.50"
  p 2 "MINTPAY COLOMBO LK" "LKR 3,333.33"
  p 3 "NETFLIX.COM +15550100000 US" "USD 11.99"
  p 34 "NETFLIX.COM +15550100000 US" "USD 9.99"
  p 64 "NETFLIX.COM +15550100000 US" "USD 9.99"
  p 6 "SOME APP +15550100000 US" "LKR 1,000.00"
  p 4 "LAKMAL PHARMACY COLOMBO 03 LK" "LKR 1,275.00"
  p 5 "ZEBRA HOLDINGS LK" "LKR 990.00"
  p 6 "UBER *TRIP HELP.UBER.COM" "LKR 1,180.00"
  p 31 "KEELLS SUPER NUGEGODA LK" "LKR 12,000.00"
  p 35 "DARAZ COLOMBO LK" "LKR 4,500.00"
  sms 2 "Withdrawal at Moratuwa-------------- Moratuwa----- LK for LKR 5,000.00 on $(D 2) 09:00 AM from card ending #1234."
  sms 1 "Dear Cardholder, Purchase at DARAZ for LKR 99,000.00 on $(D 1) 10:00 AM has been declined on your debit card ending #1234"
  sms 1 "482913 is your OTP for purchase of LKR 77,000.00 at DARAZ. Do not share."
  sms 3 "Bill settlement LKR 2,300.00 processed ref 88213"
  TR="ComBank Digital-Transfer to Other Banks LKR 7,000.00 attempted. Please use code 00000"
  sms 4 "${TR}1 to approve. Do NOT share this number with anyone."
  sms 4 "${TR}2 to approve. Do NOT share this number with anyone."
  # A credit card bill by name, and one that only shows because the card says it was paid.
  sms 9 "ComBank Digital-Transfer to Other Banks LKR 25,000.00 attempted. Please use code 000003 to approve. Do NOT share this number with anyone."
  sms 8 "Card **8812 credited with LKR 25,000.00"
  for M in 20 50; do FROM=PeoplesBank sms $M "Fund transfer  Successful. LKR 15,000.00 to SAMPATH CREDIT CARD Account ****4411 on $(TZ=Asia/Colombo date -d "$M days ago" +%F) 08:59:09. Call 1961"; done
  # Transfers whose message doesn't say who was paid: a rent, and two to a friend.
  for M in 3 33 63; do sms $M "ComBank Digital-Transfer to Other Banks LKR 45,000.00 attempted. Please use code 0001$M to approve. Do NOT share this number with anyone."; done
  for M in 7 37; do sms $M "ComBank Digital-Transfer to Other Banks LKR 2,000.00 attempted. Please use code 0002$M to approve. Do NOT share this number with anyone."; done
  FROM=BOC sms 4 "Online Transfer Credit Rs 7,000.00 To A/C No XXXXXXXXXX321. Balance available Rs 9,000.00 - Thank you for banking with BOC"
  FROM=BOCONLINE sms 4 "425401 is the one-time password (OTP) to your online payment LKR 88,000.00 from BOC Card 2462 at SOME SHOP"
  FROM=HNB sms 10 "HNB SMS ALERT: PURCHASE, Debit account:0111***4833,Location:LANKA FILLING STATION, LK,Amount(Approx.):520.00 LKR,Av.Bal:945.00 LKR,Date:$(TZ=Asia/Colombo date -d '10 days ago' +%d.%m.%y),Time:08:37, Hot Line:1"
  FROM=PeoplesBank sms 12 "Dear Sir/Madam, Your A/C 111-2222****33 has been debited by Rs. 5,025.00 (LPAY Tfr @08:58 $(TZ=Asia/Colombo date -d '12 days ago' +%d/%m/%Y)).[Av_Bal: Rs. 1,046.27 at the time of SMS generated]"
  FROM=PeoplesBank sms 12 "Fund transfer  Successful. LKR 5,000.00 to Nimal Perera Account ****7870 on $(TZ=Asia/Colombo date -d '12 days ago' +%F) 08:59:09. Call 1961"
  FROM=HSBC sms 9 "Card 1234 was used for a payment of LKR 5,000.00 at SOME SHOP"
  sms 5 "We wish to confirm a CRM Deposit at 08:37 for Rs. 6,000.00 through SOME BRANCH to your account"
} > out/seed.sql
adb push out/seed.sql /data/local/tmp/seed.sql
SMSDB=/data/user/0/com.android.providers.telephony/databases/mmssms.db
adb shell content query --uri content://sms/inbox --projection _id || true # Makes Android create the database.
adb shell "sqlite3 $SMSDB < /data/local/tmp/seed.sql"
N=$(adb shell "sqlite3 $SMSDB 'SELECT count(*) FROM sms WHERE type=1'" | tr -d '\r')
echo "Messages in the inbox: $N"; test "$N" = 35
adb shell content query --uri content://sms/inbox --projection address:date | tail -2

# What the app itself has stored.
db() { adb shell "sqlite3 /data/data/$APP/databases/wally.db \"$1\"" | tr -d '\r'; }
expect() { # description, SQL, expected answer
  local got; got=$(db "$2")
  if [ "$got" = "$3" ]; then echo "ok: $1"; else echo "::error::$1: expected '$3', got '$got'"; db "SELECT id,type,merchant,category,amountMinor,lkrMinor,excluded FROM txn"; FAILED=$((FAILED + 1)); fi
}
SPENT="SELECT sum(CASE type WHEN 'REFUND' THEN -lkrMinor ELSE lkrMinor END) FROM txn WHERE type IN ('PURCHASE','WITHDRAWAL','TRANSFER_OUT','REFUND') AND NOT excluded"

echo "== Install the previous release and import"
adb install out/old.apk
adb shell am start -W -n $APP/.MainActivity
wait_for "Allow SMS access"; shot 1-welcome-old
adb shell pm grant $APP android.permission.READ_SMS
adb shell pm grant $APP android.permission.RECEIVE_SMS
adb shell am force-stop $APP; adb shell am start -W -n $APP/.MainActivity
wait_for "Netflix costs more now"
tap Transactions; wait_for "Uber Eats"
expect "the one-time code wasn't recorded" "SELECT count(*) FROM txn WHERE amountMinor=7700000" 0
scroll_to "Zebra Holdings"
tap "Zebra Holdings"; wait_for "Vendor"; tap "Shopping"; wait_for "Do this for every"
tap "Save"; sleep 1
expect "a vendor choice is saved" "SELECT category FROM vendor_rule WHERE merchantKey='zebraholdings'" SHOPPING
SUMS="SELECT count(*)||' '||sum(amountMinor)||' '||sum(coalesce(lkrMinor,0))||' '||group_concat(DISTINCT category) FROM (SELECT * FROM txn ORDER BY category)"
BEFORE=$(db "$SPENT"); WAS=$(db "$SUMS"); echo "Before the update: $WAS, spent $BEFORE cents"

echo "== Update to $VERSION"
adb install -r out/new.apk
adb shell am start -W -n $APP/.MainActivity; wait_for "Spent"; sleep 3
expect "the database was upgraded" "PRAGMA user_version" 5
expect "nothing was lost or changed" "$SUMS" "$WAS"
expect "money moved to the user's own BOC account isn't spending" "SELECT group_concat(bank||excluded) FROM (SELECT bank,excluded FROM txn WHERE amountMinor=700000 ORDER BY bank)" "Bank of Ceylon1,Commercial Bank1"
expect "two People's Bank messages are one transfer, with its fee and payee" "SELECT merchant||amountMinor||account FROM txn WHERE bank LIKE 'People%' AND amountMinor=502500" "Nimal Perera50250033"
expect "HNB card payment" "SELECT merchant||amountMinor||category FROM txn WHERE bank LIKE 'Hatton%'" "Lanka Filling Station52000TRANSPORT"
expect "no one-time code was recorded" "SELECT count(*) FROM txn WHERE amountMinor=8800000" 0
expect "spending is the same" "$SPENT" "$BEFORE"
expect "money received on a card isn't income" "SELECT excluded FROM txn WHERE merchantKey='cardpayment'" 1
expect "the vendor choice survived" "SELECT category FROM txn WHERE merchantKey='zebraholdings'" SHOPPING
expect "ATM name" "SELECT merchant FROM txn WHERE type='WITHDRAWAL'" "ATM Moratuwa"
expect "a code sent twice is one transfer" "SELECT count(*) FROM txn WHERE merchant='Online bank transfer' AND amountMinor=700000" 1
expect "the deposit is money in" "SELECT lkrMinor FROM txn WHERE type='CREDIT' AND NOT excluded" 600000
expect "support numbers are cleaned from old names" "SELECT merchant||merchantKey FROM txn WHERE amountMinor=100000" "Some APPsomeapp"
expect "unknown wording waits for the user" "SELECT count(*) FROM review" 2
expect "no rupee amount without a rate" "SELECT count(*) FROM txn WHERE currency='USD' AND lkrMinor IS NULL" 3
shot 2-home-offline
if screen | grep -qF "Your summary for"; then PICK=head tap "Not now"; fi # At the start of a month.
tap "$(date +%B\ %Y)"; wait_for "Month"; shot 49-months; adb shell input keyevent BACK; sleep 1

echo "== Credit card bills"
wait_for "Is Sampath Credit Card a credit card bill?"; tap "Leave it out"; sleep 1
expect "both bills to that card are left out" "$SPENT" $((BEFORE - 3000000))
shot 23-undo; tap "Undo"; sleep 1
expect "that can be undone" "$SPENT" "$BEFORE"
wait_for "Is Sampath Credit Card a credit card bill?"; tap "Leave it out"; wait_for "Was this transfer a card bill?"; tap "Leave it out"; sleep 1
BEFORE=$((BEFORE - 5500000)); expect "a transfer that a card received is found too" "$SPENT" $BEFORE
gone "card bill?"

echo "== Foreign payments use the rate of their own day, plus the bank's charge"
adb shell am force-stop $APP
R() { TZ=Asia/Colombo date -d "$1 days ago" +%F; }
db "INSERT INTO rate VALUES('$(R 3)','USD',330.0),('$(R 34)','USD',320.0),('$(R 64)','USD',300.0)"
adb shell am start -W -n $APP/.MainActivity; wait_for "Spent"; sleep 3
expect "estimates" "SELECT group_concat(lkrMinor) FROM (SELECT lkrMinor FROM txn WHERE currency='USD' AND lkrEstimated ORDER BY occurredAt DESC)" "409518,330869,310190"
wait_for "Netflix costs more now"; wait_for "USD 11.99 this time, up from USD 9.99."; shot 3-home
tap "Open payment"; wait_for "Amount in USD"; adb shell input keyevent BACK; sleep 1
tap "It's fine"; sleep 1
if screen | grep -qF "costs more now"; then echo "::error::The alert is still there"; exit 1; fi; echo "ok: an alert can be dismissed"
if screen | grep -qF "more to check"; then tap "more to check"; fi; scroll_to "Hear about bills and unusual payments"; tap "Not now"
scroll_to "Next: Netflix"
tap "Next: Netflix"
wait_for "Add payment"; wait_for "Netflix"; shot 5-monthly
tap "Add payment"; wait_for "Add a monthly payment"; shot 6-add-monthly
tap "Name"; adb shell input text Gym; adb shell input keyevent TAB; adb shell input text 5000
adb shell input keyevent TAB; adb shell input text 5; adb shell input keyevent BACK; sleep 1
tap "Add"; wait_for "added by you"
expect "a payment added by hand is kept" "SELECT name||amountMinor||'-'||day FROM monthly" "Gym500000-5"
adb shell input keyevent BACK; scroll_to "Rs 9,095 a month"
tap Payments; wait_for "PickMe"; wait_for "ComBank transfers show up later"; shot 50-transactions-note; tap "Got it"; shot 7-transactions
tap "Select"; tap "PickMe"; tap "Keells"; wait_for "2 selected"; shot 24-selecting; tap "Change category"; wait_for "Move 2 payments to"; shot 25-move; tap "Travel"; sleep 1
expect "two payments moved at once" "SELECT count(*) FROM txn WHERE category='TRAVEL'" 2
tap "Undo"; sleep 1; expect "and back" "SELECT count(*) FROM txn WHERE category='TRAVEL'" 0
tap "All categories"; wait_for "Select all"; tap "Clear"; tap "Eating out"; PICK=head tap "Transport"; shot 26-filter; tap "Done"; wait_for "Eating out and Transport"; shot 27-filtered; gone "Keells"
tap "Show all"; wait_for "Keells"
scroll_to "Netflix"
tap Netflix; wait_for "Amount in USD"; shot 8-edit-foreign
adb shell input swipe 500 1500 500 500 400; wait_for "Monthly payment"
adb shell input keyevent BACK; sleep 1

echo "== Income, saving goal and a limit"
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
tap Home; top; scroll_to "How much can you still spend?"; tap "How much can you still spend?"; wait_for "Saving goal"
tap "Income"; wait_for "Recent deposits"; shot 11-income; tap "Rupees per month"; adb shell input text 200000; sleep 1; tap Save; sleep 1
expect "income is saved, for earlier months too" "SELECT once||amountMinor||(month<strftime('%Y-%m','now')) FROM income" "0200000001"
tap "Saving goal"; tap "Percent of income"; adb shell input text 20; sleep 1; tap Save; sleep 1
expect "the goal is saved" "SELECT percent FROM goal" "20.0"
tap "Eating out"; tap "Rupees per month"; adb shell input text 2200; sleep 1; tap Save; sleep 1
expect "the limit is saved" "SELECT amountMinor FROM category_limit WHERE category='FOOD'" 220000
shot 12-budget; adb shell input swipe 500 1800 500 400 300; shot 13-budget-lower
adb shell input keyevent BACK; sleep 1; top; wait_for "Left to spend"; shot 14-home-budget; scroll_to "Close to your limit"

echo "== A message arrives while the app is closed"
adb shell input keyevent HOME; sleep 2
adb shell "kill -9 \$(pidof $APP)"; sleep 1
if adb shell pidof $APP; then echo "::error::Wally is still running"; exit 1; fi
adb emu sms send COMBANK "Dear Cardholder, Purchase at LIVE TEST CAFE for LKR 100.00 on $(D 0) 06:20 AM has been authorised on your debit card ending #1234."
sleep 6
LIVE="SELECT count(*) FROM txn WHERE merchant='Live Test Cafe'"
expect "recorded before opening the app" "$LIVE" 1
adb shell dumpsys notification --noredact | grep -A60 "pkg=$APP" | grep -E 'android.(title|text)=' | head -4 | tee out/notification.txt
grep -q "Eating out: limit reached" out/notification.txt; echo "ok: the limit notification appeared"
adb shell cmd statusbar expand-notifications; shot 15-notification; adb shell cmd statusbar collapse; sleep 1
adb shell am start -W -n $APP/.MainActivity; sleep 4
expect "still once after the inbox scan" "$LIVE" 1

echo "== The same shop charges twice in one minute"
adb shell input keyevent HOME; sleep 2
adb shell "kill -9 \$(pidof $APP)"; sleep 1
adb emu sms send COMBANK "Dear Cardholder, Purchase at LIVE TEST CAFE for LKR 100.00 on $(D 0) 06:20 AM has been authorised on your debit card ending #1234."
sleep 14
expect "the second charge is recorded" "$LIVE" 2
adb shell dumpsys notification --noredact | grep -A60 "pkg=$APP" | grep -E 'android.(title|text)=' | tee out/notification2.txt | head -8
grep -q "Charged twice at Live Test Cafe?" out/notification2.txt; echo "ok: the double charge notification appeared"
adb shell am start -W -n $APP/.MainActivity; sleep 4
expect "still two after another scan" "$LIVE" 2
adb shell cmd statusbar collapse; adb shell input keyevent BACK; sleep 1; adb shell cmd statusbar collapse
adb shell am start -W -n $APP/.MainActivity; sleep 2
top; wait_for "Charged twice at Live Test Cafe?"; shot 18-double-charge

echo "== Names for transfers"
top; if screen | grep -qF "more to check"; then tap "more to check"; fi; scroll_to "transfers for?"; shot 51-names-card; tap "Name them"; wait_for "Add a name"; shot 52-names
PICK=head tap "Add a name"; type_in "Paid to" Landlord; adb shell input keyevent BACK; sleep 1; tap "Bills"; tap "Also the 2 other"; shot 53-name-sheet; tap "Save"; wait_for "Saved 3 transfers as Landlord"
expect "three transfers got a name at once" "SELECT count(*) FROM txn WHERE merchant='Landlord' AND category='BILLS'" 3
tap "Undo"; sleep 1; expect "and back" "SELECT count(*) FROM txn WHERE merchant='Landlord'" 0
PICK=head tap "Add a name"; type_in "Paid to" Landlord; adb shell input keyevent BACK; sleep 1; tap "Bills"; tap "Also the 2 other"; tap "Save"; sleep 1
PICK=head tap "Add a name"; type_in "Paid to" Kamala; adb shell input keyevent BACK; sleep 1; tap "Save"; sleep 1; wait_for "Kamala"; shot 54-suggestion; PICK=head tap "Kamala"; sleep 1
expect "a suggestion names the next one" "SELECT count(*) FROM txn WHERE merchant='Kamala'" 2
adb shell input keyevent BACK; sleep 1; tap Home; top; scroll_to "a month"; tap "a month"; wait_for "Landlord"; echo "ok: a named monthly transfer is a bill"; shot 55-monthly-rent; adb shell input keyevent BACK; sleep 1

echo "== Messages that Android held back"
notes() { adb shell dumpsys notification --noredact | grep -A60 "pkg=$APP" | grep -E 'android.(title|text)='; }
late() { { sms 0 "ComBank Digital-Transfer to Other Banks LKR $1 attempted. Please use code 000$2 to approve. Do NOT share this number with anyone."; } > out/late.sql; adb push out/late.sql /data/local/tmp/late.sql >/dev/null; adb shell "sqlite3 $SMSDB < /data/local/tmp/late.sql"; }
check_now() { adb shell cmd jobscheduler run -f $APP 1; sleep 8; }
adb shell dumpsys jobscheduler | grep -q "$APP/.sms.InboxCheck"; echo "ok: regular checks are planned"
adb shell input keyevent HOME; sleep 2; adb shell "kill -9 \$(pidof $APP)"; sleep 1
late 3,210.00 301; check_now # No broadcast, as after the three hours.
expect "found while Wally is closed" "SELECT count(*) FROM txn WHERE amountMinor=321000" 1
check_now; expect "and only once" "SELECT count(*) FROM txn WHERE amountMinor=321000" 1
adb shell am start -W -n $APP/.MainActivity; sleep 5; tap Payments; late 4,321.00 302
wait_for "4,321.00" || true; for _ in $(seq 8); do if screen | grep -qF "4,321.00"; then break; fi; sleep 5; done
wait_for "4,321.00"; expect "found while Wally is open" "SELECT count(*) FROM txn WHERE amountMinor=432100" 1

echo "== Bills nearly due, and the summary of a month"
ZONE=$(adb shell getprop persist.sys.timezone | tr -d '\r'); H=$((10#$(date -u +%H))) # Wally is quiet at night, so make it noon.
adb shell am force-stop $APP; adb shell cmd alarm set-timezone "Etc/GMT$([ $H -ge 12 ] && echo "+$((H - 12))" || echo "-$((12 - H))")"; sleep 2; adb shell date
db "UPDATE monthly SET day=$(adb shell "date -d @\$((\$(date +%s) + 86400)) +%d" | tr -d '\r' | sed 's/^0//') WHERE name='Gym'"
DAY=$(adb shell date +%d | tr -d '\r' | sed 's/^0//')
adb shell "sed -i 's/name=\"startDay\" value=\"1\"/name=\"startDay\" value=\"$DAY\"/' /data/data/$APP/shared_prefs/wally.xml"
adb shell "sed -i -e '/name=\"seenRecap\"/d' -e '/name=\"toldMonth\"/d' /data/data/$APP/shared_prefs/wally.xml" # On the 1st, the same month was already waved away above.
adb shell cat /data/data/$APP/shared_prefs/wally.xml | grep -q startDay || adb shell "sed -i 's#</map>#<int name=\"startDay\" value=\"$DAY\" /></map>#' /data/data/$APP/shared_prefs/wally.xml"
adb shell am start -W -n $APP/.MainActivity; sleep 3; adb shell input keyevent HOME; sleep 2; check_now
notes | tee out/news.txt; grep -q "Gym is due tomorrow" out/news.txt || fail "No bill reminder"; grep -q "Your summary for" out/news.txt || fail "No summary notification"
adb shell cmd statusbar expand-notifications; shot 56-news; adb shell cmd statusbar collapse; sleep 1
adb shell am start -W -n $APP/.MainActivity; sleep 3; tap Home; top; wait_for "Your summary for"; shot 57-summary-card; tap "See it"; wait_for "You spent"; shot 58-summary; adb shell input swipe 500 1900 500 500 300; shot 59-summary-lower; adb shell input keyevent BACK; sleep 1; gone "Your summary for"
adb shell cmd notification cancel_all 2>/dev/null || true; check_now; test "$(notes | grep -c 'Gym is due')" -le 1; echo "ok: said once"
adb shell am force-stop $APP; adb shell cmd alarm set-timezone "$ZONE"; adb shell "sed -i 's/name=\"startDay\" value=\"$DAY\"/name=\"startDay\" value=\"1\"/' /data/data/$APP/shared_prefs/wally.xml"

echo "== Widget"
adb shell am start -W -n $APP/.MainActivity; sleep 3; tap Settings; scroll_to "Add a widget"; tap "Add a widget"; sleep 3; shot 60-add-widget
for L in "Add to home screen" "ADD TO HOME SCREEN" "Add automatically" "ADD AUTOMATICALLY"; do if screen | grep -qF "$L"; then tap "$L"; break; fi; done; sleep 2
adb shell input keyevent HOME; wait_for "Left to spend"; shot 61-widget; tap "Add expense"; wait_for "Amount in rupees"; echo "ok: the widget shows the budget and adds an expense"; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1

echo "== Trends"
adb shell am force-stop $APP
{
  row() { # months ago, vendor, category, rupees
    echo "INSERT INTO txn(type,amountMinor,currency,lkrMinor,merchant,merchantKey,category,occurredAt,bank,note,excluded,lkrEstimated) VALUES('PURCHASE',$4*100,'LKR',$4*100,'$2',lower(replace('$2',' ','')),'$3',strftime('%s','now','start of month','-$1 months','+5 days','+$5 minutes')*1000,'Commercial Bank','',0,0);"
  }
  for M in $(seq 13); do
    row "$M" Keells GROCERIES $((24000 + (M * 37 % 9) * 1500)) 1; row "$M" PickMe TRANSPORT $((6000 + (M * 13 % 5) * 900)) 2; row "$M" "Java Lounge" FOOD 5000 3
    row "$M" Daraz SHOPPING $((M == 1 ? 500 : 9000)) 4
  done
  row 1 "Uber Eats" FOOD 11500 5; row 2 "Uber Eats" FOOD 3000 5
} > out/year.sql
adb push out/year.sql /data/local/tmp/year.sql; adb shell "sqlite3 /data/data/$APP/databases/wally.db < /data/local/tmp/year.sql"
adb shell am start -W -n $APP/.MainActivity; sleep 3
tap Trends; wait_for "Average Rs"; scroll_to "Mostly Uber Eats"; echo "ok: it says what changed and why"; shot 20-trends-lower
top; shot 19-trends
PICK=head tap Groceries; PICK=head tap Transport; wait_for "Groceries and Transport"
LAST=$(db "SELECT printf('%,d',(sum(lkrMinor)+50)/100) FROM txn WHERE category IN ('GROCERIES','TRANSPORT') AND NOT excluded AND strftime('%Y-%m',occurredAt/1000,'unixepoch')=strftime('%Y-%m','now','start of month','-1 month')")
wait_for "Rs $LAST"; echo "ok: two categories add up to Rs $LAST"; shot 21-trends-two
tap "Groceries and Transport"; tap "Select all"; tap "Transfers"; tap "Done"; wait_for "All except Transfers"; shot 28-trends-except

echo "== Settings"
tap Settings; sleep 1; shot 29-settings; scroll_to "Supported banks"; shot 30-settings-lower; tap "Supported banks"; wait_for "Bank of Ceylon"; shot 9-banks; adb shell input keyevent BACK; sleep 1; top
tap "Your month"; wait_for "Starts on day"; tap "Starts on day"; adb shell input keyevent MOVE_END; adb shell input keyevent DEL; adb shell input text 25; sleep 1; shot 16-start-day; tap Save; sleep 1
adb shell cat /data/data/$APP/shared_prefs/wally.xml | grep -q 'name="startDay" value="25"' || fail "Wrong setting"; echo "ok: the month starts on the 25th"
tap Home; top; wait_for "Left to spend"; shot 17-home-payday
# Keep only an income from this calendar month, then start the month on the last day, which is usually still to come.
adb shell am force-stop $APP
db "DELETE FROM income; DELETE FROM goal; INSERT INTO income VALUES(strftime('%Y-%m','now'),0,30000000); INSERT INTO goal VALUES(strftime('%Y-%m','now'),10.0,NULL)"
adb shell "sed -i 's/name=\"startDay\" value=\"25\"/name=\"startDay\" value=\"1\"/' /data/data/$APP/shared_prefs/wally.xml"
adb shell am start -W -n $APP/.MainActivity; wait_for "Left to spend"
tap Settings; tap "Your month"; wait_for "Starts on day"; tap "Starts on day"; adb shell input keyevent MOVE_END; adb shell input keyevent DEL; adb shell input text 31; sleep 1; tap Save; sleep 1
tap Home; top; wait_for "Left to spend"; echo "ok: the budget follows a new start day"

echo "== Own categories"
tap Settings; top; tap "Categories"; wait_for "Add category"; tap "Add category"; type_in "Name" "Rent"; adb shell input keyevent BACK; sleep 1; tap "Icon: key"; shot 31-new-category; tap "Add"; sleep 1
RENT=$(db "SELECT category FROM category WHERE label='Rent' AND icon='key'"); echo "$RENT" | grep -q '^own:'; echo "ok: a category was added"
scroll_to "Travel"; tap "Travel"; wait_for "Hide"; shot 47-edit-category; tap "Hide"; tap "Save"; sleep 1
expect "a category can be hidden" "SELECT hidden FROM category WHERE category='TRAVEL'" 1
top; shot 32-categories; adb shell input keyevent BACK; sleep 1
tap Home; top; tap "Add expense or money in"; wait_for "Amount in rupees"; type_in "Amount in rupees" 45000; type_in "Vendor" Landlord; adb shell input keyevent BACK; sleep 1; tap "Rent"; gone "Travel"; shot 33-add; tap "Save"; sleep 1
expect "and used" "SELECT amountMinor FROM txn WHERE category='$RENT'" 4500000

echo "== Money in"
tap Home; top; tap "Add expense or money in"; wait_for "Amount in rupees"; tap "Money in"; type_in "Amount in rupees" 50000; type_in "From" Salary; adb shell input keyevent BACK; sleep 1; gone "Category"; shot 70-money-in; tap "Save"; sleep 1
expect "money in is saved as income" "SELECT type||merchant||category||(bank IS NULL) FROM txn WHERE amountMinor=5000000" "CREDITSalaryINCOME1"
tap Payments; top; wait_for "+Rs 50,000"; echo "ok: and listed as money in"

echo "== Splitting with friends"
tap Split; wait_for "Share costs with friends"; shot 71-split-empty; tap "New group"; type_in "Group name" "Ella%strip"; type_in "Your name" Rehan; type_in "s name" Kamal; tap "Add"; type_in "s name" Nimali; adb shell input keyevent BACK; sleep 1; shot 72-new-group; tap "Save"; wait_for "No expenses yet"; shot 73-group-empty
expect "the group has three people" "SELECT group_concat(name||isMe) FROM split_person" "Rehan1,Kamal0,Nimali0"
add() { tap "Add shared expense"; wait_for "Paid by"; type_in "Amount in rupees" "$1"; type_in "What was it for" "$2"; adb shell input keyevent BACK; sleep 1; }
add 9000 Dinner; wait_for "Rs 3,000"; shot 74-split-form; tap "Save"; wait_for "Who pays whom"
expect "what I paid is added, with only my part counted" "SELECT amountMinor||' '||shareMinor||' '||(bank IS NULL) FROM txn WHERE merchant='Dinner'" "900000 300000 1"
add 6000 "Van%shire"; PICK=head tap "Kamal"; tap "Save"; sleep 1
expect "when a friend paid, my part is my spending" "SELECT amountMinor||coalesce(shareMinor,'-') FROM txn WHERE merchant='Van hire'" "200000-"
add 8420.50 Groceries; scroll_to "Which payment was it?"; wait_for "Keells, "; shot 75-which-payment; tap "Save"; sleep 1
expect "a bank payment is found and not added twice" "SELECT group_concat(merchant||shareMinor) FROM txn WHERE amountMinor=842050" "Keells280684"
top; wait_for "Nimali pays you"; wait_for "Rs 7,806.83"; wait_for "Rs 1,806.83"; shot 76-group; tap "Totals"; wait_for "Their part"; shot 77-totals; adb shell input keyevent BACK; sleep 1
tap "Kamal pays you"; wait_for "Record payment"; shot 78-settle; tap "Record payment"; sleep 2; gone "Kamal pays you"; wait_for "Kamal paid you"
expect "settling up is recorded" "SELECT count(*)||sum(amountMinor) FROM split_expense WHERE settlement" "1180683"
tap "Kamal paid you"; tap "Delete this payment"; wait_for "Kamal pays you"; tap "Undo"; sleep 2; gone "Kamal pays you"; echo "ok: a payment can be deleted and brought back"
tap "Dinner"; wait_for "Shared expense"; adb shell input swipe 500 1500 500 900 300; tap "Percent"; type_in "You, percent" 50; type_in "Kamal, percent" 30; adb shell input keyevent BACK; sleep 1; wait_for "20% left to divide"; shot 79-percent; tap "Close"; tap "Leave"; sleep 1
tap "Share with friends"; type_in "How to pay you" "Sample%sBank%s000"; adb shell input keyevent BACK; sleep 1; shot 80-share; tap "Picture"; sleep 5; shot 81-share-picture
adb pull "/data/data/$APP/cache/shared/Ella trip.png" out/82-picture.png; echo "ok: a picture was made"; adb shell input keyevent BACK; sleep 2
tap "Share with friends"; tap "Link"; sleep 5; shot 83-share-link
LINK=$(screen | grep -oE 'split/#[A-Za-z0-9_-]+' | head -1 || true); echo "Link of ${#LINK} characters"
node -e 'const g=require("./docs/split/split.js").decode(process.argv[1].split("#")[1]);console.log(g.name,g.people.join(),g.debts.length,g.lines.length)' "$LINK" | tee out/link.txt || true
grep -q "Ella trip Rehan,Kamal,Nimali 1 4" out/link.txt || fail "The web page can't read the link"
adb shell input keyevent BACK; sleep 2; adb shell input keyevent BACK; sleep 1; wait_for "You get back"; shot 84-split
tap Payments; top; wait_for "Your part Rs 3,000"; shot 85-payments; tap "Dinner"; wait_for "Shared expense"; echo "ok: its payment leads to the shared expense"; tap "Close"; sleep 1
scroll_to "PickMe"; tap "PickMe"; scroll_to "Split with friends"; shot 86-editor-split; tap "Split with friends"; wait_for "Ella trip"; wait_for "What was it for?"; shot 87-split-payment; tap "Save"; sleep 1
expect "a bank payment can be split from the list" "SELECT shareMinor FROM txn WHERE merchant='PickMe' AND amountMinor=64000" 21334

echo "== Backup"
prefs() { adb shell cat /data/data/$APP/shared_prefs/wally.xml; }
STATE="SELECT (SELECT count(*)||' '||sum(amountMinor)||' '||sum(coalesce(lkrMinor,0))||' '||sum(excluded)||' '||sum(occurredAt) FROM txn)||' '||(SELECT count(*)||min(label) FROM category)||' '||(SELECT count(*) FROM leave_out)||' '||(SELECT count(*) FROM vendor_rule)||' '||(SELECT count(*) FROM seen_sms)||' '||(SELECT sum(amountMinor) FROM category_limit)||' '||(SELECT group_concat(name) FROM monthly)||' '||(SELECT count(*) FROM review)||' '||(SELECT percent FROM goal)||' '||(SELECT sum(amountMinor) FROM income)||' '||(SELECT count(*)||' '||sum(shareMinor) FROM txn WHERE shareMinor NOT NULL)||' '||(SELECT count(*)||' '||sum(isMe) FROM split_person)||' '||(SELECT count(*)||' '||sum(amountMinor)||' '||sum(settlement)||' '||sum(ownTxn) FROM split_expense)||' '||(SELECT sum(paidMinor-2*owedMinor+3*weight) FROM split_part)||' '||(SELECT count(*) FROM split_expense e JOIN txn t ON t.id=e.txnId AND t.merchant IN (e.title,'Keells'))"
FULL=$(db "$STATE"); echo "Now: $FULL"
tap Settings; scroll_to "Backup"; tap "Backup"; wait_for "Save a backup"; shot 34-backup; tap "Save a backup"; wait_for "Set a backup password"
type_in "Password" "test-pass-1"; adb shell input keyevent TAB; type_in "Same password again" "test-pass-1"; adb shell input keyevent BACK; sleep 1; shot 35-password; tap "Continue"
picker() { for _ in $(seq 15); do for L in "$@"; do if screen | grep -qiE "text=\"$L\"[^>]*enabled=\"true\""; then tap "$(screen | grep -oiE "text=\"$L\"" | head -1 | cut -d'"' -f2)"; return; fi; done; sleep 1; done; fail "The file picker never offered: $*"; shot "failure-$FAILED"; screen | grep -oE 'text="[^"]+"' | head -40; }
picker SAVE; wait_for "Backup saved"
FILE=$(adb shell "find /sdcard/ -name 'wally-backup-*.wally' 2>/dev/null" | tr -d '\r' | head -1); echo "Saved as $FILE"; adb pull "$FILE" out/backup.wally
test "$(head -c 8 out/backup.wally)" = WALLYBK1; if grep -qaiE 'keells|merchant' out/backup.wally; then echo "::error::The backup is readable"; exit 1; fi; echo "ok: the file is encrypted"
db "DELETE FROM txn; DELETE FROM category; DELETE FROM leave_out; DELETE FROM vendor_rule; DELETE FROM seen_sms; DELETE FROM category_limit; DELETE FROM monthly; DELETE FROM review; DELETE FROM goal; DELETE FROM income; DELETE FROM split_group; DELETE FROM split_person; DELETE FROM split_expense; DELETE FROM split_part"
adb shell am force-stop $APP; adb shell pm revoke $APP android.permission.READ_SMS || true # So the inbox can't fill the gaps.
adb shell am start -W -n $APP/.MainActivity; sleep 2; shot 46-welcome; if screen | grep -qF "by hand instead"; then tap "by hand instead"; fi
tap Settings; scroll_to "Backup"; tap "Backup"; wait_for "Restore a backup"; tap "Restore a backup"; sleep 4; shot 36-picker; tap "wally-backup-"; wait_for "Restore this backup?"
type_in "Backup password" "wrong-pass"; adb shell input keyevent BACK; sleep 1; tap "Restore"; wait_for "open it. Check the password"; shot 37-wrong-password
expect "a wrong password changes nothing" "SELECT count(*) FROM txn" 0
tap "Backup password"; adb shell input keyevent MOVE_END; for _ in $(seq 12); do adb shell input keyevent DEL; done; adb shell input text "test-pass-1"; adb shell input keyevent BACK; sleep 1; tap "Restore"; wait_for "Restored"; shot 38-restored
expect "everything came back" "$STATE" "$FULL"
adb shell pm grant $APP android.permission.READ_SMS; adb shell am force-stop $APP; adb shell am start -W -n $APP/.MainActivity; sleep 6
expect "reading the inbox again adds nothing twice" "$STATE" "$FULL"

echo "== Weekly backup"
adb shell mkdir -p /sdcard/Documents; adb shell "for D in 01 02 03 04 05; do echo old > /sdcard/Documents/wally-weekly-2026-01-\$D.wally; done; echo mine > /sdcard/Documents/my-notes.txt"
tap Settings; scroll_to "Backup"; tap "Backup"; wait_for "Back up every week"; tap "Back up every week"; picker "USE THIS FOLDER"; picker ALLOW; sleep 4; shot 39-weekly
adb shell ls /sdcard/Documents | tr -d '\r' | tee out/weekly.txt
grep -q "wally-weekly-$(adb shell date +%F | tr -d '\r').wally" out/weekly.txt; test "$(grep -c wally-weekly out/weekly.txt)" = 4; grep -q my-notes out/weekly.txt; echo "ok: saved, the oldest removed, other files left alone"
week_later() { adb shell am force-stop $APP; adb shell "sed -i 's/name=\"backupWeeklyAt\" value=\"[0-9]*\"/name=\"backupWeeklyAt\" value=\"1000\"/' /data/data/$APP/shared_prefs/wally.xml"; }
week_later; adb shell "mv /sdcard/Documents /sdcard/Moved"; adb shell am start -W -n $APP/.MainActivity; wait_for "weekly backup didn"; echo "ok: it says when the folder is gone"; shot 40-weekly-failed
adb shell "rm -rf /sdcard/Documents; mv /sdcard/Moved /sdcard/Documents; rm /sdcard/Documents/wally-weekly-*"; week_later; adb shell am start -W -n $APP/.MainActivity; sleep 5
adb shell ls /sdcard/Documents | grep -q wally-weekly; prefs | grep -q 'name="backupFailed" value="false"' || fail "Wrong setting"; echo "ok: and recovers by itself"

echo "== Theme"
tap Settings; top; scroll_to "Theme"; tap "Theme"; tap "Dark"; tap "Done"; sleep 1; prefs | grep -q '"theme">DARK'; shot 41-settings-dark; tap Home; top; shot 10-dark; tap Payments; shot 42-transactions-dark; tap Split; shot 88-split-dark; tap "Ella trip"; shot 89-group-dark; adb shell input keyevent BACK; sleep 1; tap Trends; shot 22-trends-dark
adb shell cmd uimode night yes; tap Settings; scroll_to "Theme"; tap "Theme"; tap "Light"; tap "Done"; tap Home; top; shot 43-light-on-dark-phone; adb shell cmd uimode night no

echo "== Lock"
adb shell locksettings set-pin 1234; tap Settings; scroll_to "Lock Wally"; tap "Lock Wally"; sleep 3; shot 44-turn-on-lock; adb shell input text 1234; adb shell input keyevent ENTER; sleep 3
top; shot 48-settings-locked; prefs | grep -q 'name="lock" value="true"' || fail "Wrong setting"; echo "ok: the lock is on"
adb shell am force-stop $APP; adb shell am start -W -n $APP/.MainActivity; sleep 4; adb shell input keyevent BACK; sleep 2 # Closes the keyboard.
if ! screen | grep -qF "Wally is locked"; then adb shell input keyevent BACK; sleep 2; fi
wait_for "Wally is locked"; gone "Settings"; gone "Rs "; shot 45-locked
adb shell input keyevent HOME; sleep 2; if ! screen | grep -qF "Hidden"; then adb shell input swipe 900 1000 100 1000 200; fi; wait_for "Hidden"; gone "Left to spend"; echo "ok: the widget hides the amounts too"; shot 62-widget-locked; tap "Tap to show"; sleep 3; adb shell input keyevent BACK; sleep 2; if ! screen | grep -qF "Wally is locked"; then adb shell input keyevent BACK; sleep 2; fi
tap "Unlock"; sleep 3; adb shell input text 9999; adb shell input keyevent ENTER; sleep 3; gone "Payments"; adb shell input text 1234; adb shell input keyevent ENTER; sleep 3; wait_for "Show amounts on the widget?"; echo "ok: only the right PIN opens it"
shot 63-widget-question; tap "Show amounts"; wait_for "Payments"; adb shell input keyevent HOME; sleep 2; if ! screen | grep -qF "Add expense"; then adb shell input swipe 900 1000 100 1000 200; fi; wait_for "Rs "; gone "Hidden"; echo "ok: after a yes the widget shows amounts although the lock is on"; shot 64-widget-shown; adb shell am start -W -n $APP/.MainActivity; sleep 2
tap Settings; scroll_to "Show amounts on the widget"; echo "ok: and that can be changed in Settings"
adb shell input keyevent HOME; sleep 2; adb shell am start -W -n $APP/.MainActivity; sleep 2; wait_for "Payments"; echo "ok: a short trip doesn't lock it"
adb shell locksettings clear --old 1234; adb shell am force-stop $APP; adb shell am start -W -n $APP/.MainActivity; sleep 3; wait_for "Payments"; echo "ok: without a screen lock nobody is shut out"
if [ $FAILED -gt 0 ]; then echo "::error::$FAILED checks failed"; exit 1; fi
echo "All emulator checks passed" | tee out/result.txt
