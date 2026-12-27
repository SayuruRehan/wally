#!/usr/bin/env bash
# Runs the app on an emulator with made-up bank messages. Used by CI.
set -Eeuo pipefail
trap 'echo "::error::Failed at line $LINENO" >&2' ERR
APP=io.github.sayururehan.wally
mkdir -p out
VERSION=$(cat version.txt)
adb shell svc wifi disable; adb shell svc data disable # Nothing here may depend on the internet.

shot() { sleep 2; adb exec-out screencap -p > "out/$1.png"; }
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true; adb shell cat /sdcard/ui.xml; }
wait_for() {
  for _ in $(seq 20); do if screen | grep -qF "$1"; then return; fi; sleep 1; done
  echo "::error::Never saw on screen: $1"; screen | grep -oE 'text="[^"]+"' | head -60; adb logcat -d -t 200 '*:E'; shot failure; exit 1
}
scroll_to() { # Scrolls down from the top until the text is on screen.
  adb shell input swipe 500 600 500 1800 150; adb shell input swipe 500 600 500 1800 150; sleep 1
  for _ in $(seq 12); do if screen | grep -qF "$1"; then sleep 1; return; fi; adb shell input swipe 500 1500 500 900 400; done
  wait_for "$1"
}
tap() {
  local b; b=$(screen | tr '>' '\n' | grep -F -e "text=\"$1\"" -e "content-desc=\"$1\"" | tail -1 | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | tr '\n' ' ')
  # shellcheck disable=SC2086
  set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 1
}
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
  # Banks that the previous release doesn't know.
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
echo "Messages in the inbox: $N"; test "$N" = 26
adb shell content query --uri content://sms/inbox --projection address:date | tail -2

# What the app itself has stored.
db() { adb shell "sqlite3 /data/data/$APP/databases/wally.db \"$1\"" | tr -d '\r'; }
expect() { # description, SQL, expected answer
  local got; got=$(db "$2")
  if [ "$got" = "$3" ]; then echo "ok: $1"; else echo "::error::$1: expected '$3', got '$got'"; db "SELECT id,type,merchant,category,amountMinor,lkrMinor,excluded FROM txn"; exit 1; fi
}
SPENT="SELECT sum(CASE type WHEN 'REFUND' THEN -lkrMinor ELSE lkrMinor END) FROM txn WHERE type IN ('PURCHASE','WITHDRAWAL','TRANSFER_OUT','REFUND') AND NOT excluded"

echo "== Install the previous release and import"
adb install out/old.apk
adb shell am start -W -n $APP/.MainActivity
wait_for "Allow SMS access"; shot 1-welcome-old
adb shell pm grant $APP android.permission.READ_SMS
adb shell pm grant $APP android.permission.RECEIVE_SMS
adb shell am force-stop $APP; adb shell am start -W -n $APP/.MainActivity
wait_for "1 bank message needs a look"
tap Transactions; wait_for "Uber Eats"
expect "the one-time code wasn't recorded" "SELECT count(*) FROM txn WHERE amountMinor=7700000" 0
adb shell input swipe 500 1700 500 700 400; sleep 1
tap "Zebra Holdings"; wait_for "Leave out of my spending"; tap "Shopping"; wait_for "Do this for every"
tap "Save"; sleep 1
expect "a vendor choice is saved" "SELECT category FROM vendor_rule WHERE merchantKey='zebraholdings'" SHOPPING
BEFORE=$(db "$SPENT"); COUNT=$(db "SELECT count(*) FROM txn"); echo "Before the update: $COUNT entries, $BEFORE cents"

echo "== Update to $VERSION"
adb install -r out/new.apk
adb shell am start -W -n $APP/.MainActivity; wait_for "Spent"; sleep 3
expect "the database was upgraded" "PRAGMA user_version" 3
expect "nothing was lost, and 3 entries came from other banks" "SELECT count(*) FROM txn" $((COUNT + 3))
expect "money moved to the user's own BOC account isn't spending" "SELECT group_concat(bank||excluded) FROM (SELECT bank,excluded FROM txn WHERE amountMinor=700000 ORDER BY bank)" "Bank of Ceylon1,Commercial Bank1"
expect "two People's Bank messages are one transfer, with its fee and payee" "SELECT merchant||amountMinor||account FROM txn WHERE bank LIKE 'People%'" "Nimal Perera50250033"
expect "HNB card payment" "SELECT merchant||amountMinor||category FROM txn WHERE bank LIKE 'Hatton%'" "Lanka Filling Station52000TRANSPORT"
expect "no one-time code was recorded" "SELECT count(*) FROM txn WHERE amountMinor=8800000" 0
expect "spending adds up" "$SPENT" $((BEFORE - 700000 + 502500 + 52000))
expect "the vendor choice survived" "SELECT category FROM txn WHERE merchantKey='zebraholdings'" SHOPPING
expect "ATM name" "SELECT merchant FROM txn WHERE type='WITHDRAWAL'" "ATM Moratuwa"
expect "a code sent twice is one transfer" "SELECT count(*) FROM txn WHERE merchant='Online bank transfer'" 1
expect "the deposit is money in" "SELECT lkrMinor FROM txn WHERE type='CREDIT' AND NOT excluded" 600000
expect "support numbers are cleaned from old names" "SELECT merchant||merchantKey FROM txn WHERE amountMinor=100000" "Some APPsomeapp"
expect "unknown wording waits for the user" "SELECT count(*) FROM review" 2
expect "no rupee amount without a rate" "SELECT count(*) FROM txn WHERE currency='USD' AND lkrMinor IS NULL" 3
shot 2-home-offline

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
wait_for "Hear about unusual payments"; tap "Not now"
scroll_to "Next: Netflix"
B=$(screen | tr '>' '\n' | grep -F 'a month"' | head -1 | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | tr '\n' ' ')
# shellcheck disable=SC2086
set -- $B; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
wait_for "Add payment"; wait_for "Netflix"; shot 5-monthly
tap "Add payment"; wait_for "Add a monthly payment"; shot 6-add-monthly
tap "Name"; adb shell input text Gym; adb shell input keyevent TAB; adb shell input text 5000
adb shell input keyevent TAB; adb shell input text 5; adb shell input keyevent BACK; sleep 1
tap "Add"; wait_for "added by you"
expect "a payment added by hand is kept" "SELECT name||amountMinor||'-'||day FROM monthly" "Gym500000-5"
adb shell input keyevent BACK; scroll_to "Rs 9,095 a month"
tap Transactions; wait_for "PickMe"; wait_for "ComBank"; shot 7-transactions
adb shell input swipe 500 1500 500 900 400; sleep 1
tap Netflix; wait_for "Amount in USD"; shot 8-edit-foreign
adb shell input swipe 500 1500 500 500 400; wait_for "Monthly payment"
adb shell input keyevent BACK; sleep 1

echo "== Income, saving goal and a limit"
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
tap Home; adb shell input swipe 500 700 500 1700 300; sleep 1
for _ in 1 2; do adb shell input swipe 500 600 500 1800 150; done; sleep 2; tap "How much can you still spend?"; wait_for "Saving goal"
tap "Income"; wait_for "Recent deposits"; shot 11-income; tap "Rupees per month"; adb shell input text 200000; sleep 1; tap Save; sleep 1
expect "income is saved, for earlier months too" "SELECT once||amountMinor||(month<strftime('%Y-%m','now')) FROM income" "0200000001"
tap "Saving goal"; tap "Percent of income"; adb shell input text 20; sleep 1; tap Save; sleep 1
expect "the goal is saved" "SELECT percent FROM goal" "20.0"
tap "Eating out"; tap "Rupees per month"; adb shell input text 2200; sleep 1; tap Save; sleep 1
expect "the limit is saved" "SELECT amountMinor FROM category_limit WHERE category='FOOD'" 220000
shot 12-budget; adb shell input swipe 500 1800 500 400 300; shot 13-budget-lower
adb shell input keyevent BACK; wait_for "Left to spend"; shot 14-home-budget; scroll_to "Close to your limit"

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
wait_for "Charged twice at Live Test Cafe?"; shot 18-double-charge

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
tap Trends; wait_for "Average Rs"; wait_for "Eating out up Rs"; wait_for "mostly Uber Eats"; echo "ok: it says what changed and why"; shot 19-trends
adb shell input swipe 500 1700 500 700 400; shot 20-trends-lower
for _ in 1 2 3; do adb shell input swipe 500 600 500 1800 150; done; sleep 2; tap Groceries; sleep 1; shot 21-trends-category

tap Settings; scroll_to "See all supported banks"; tap "See all supported banks"; sleep 1; shot 9-banks; for _ in 1 2; do adb shell input swipe 500 600 500 1800 150; done; sleep 1
tap "Starts on day"; adb shell input keyevent MOVE_END; adb shell input keyevent DEL; adb shell input text 25; sleep 1; shot 16-start-day
adb shell cat /data/data/$APP/shared_prefs/wally.xml | grep -q 'name="startDay" value="25"'; echo "ok: the month starts on the 25th"
adb shell input keyevent BACK; sleep 1; tap Home; wait_for "Left to spend"; shot 17-home-payday
# Keep only an income from this calendar month, then start the month on the last day, which is usually still to come.
adb shell am force-stop $APP
db "DELETE FROM income; DELETE FROM goal; INSERT INTO income VALUES(strftime('%Y-%m','now'),0,30000000); INSERT INTO goal VALUES(strftime('%Y-%m','now'),10.0,NULL)"
adb shell "sed -i 's/name=\"startDay\" value=\"25\"/name=\"startDay\" value=\"1\"/' /data/data/$APP/shared_prefs/wally.xml"
adb shell am start -W -n $APP/.MainActivity; wait_for "Left to spend"
tap Settings; wait_for "Starts on day"; tap "Starts on day"; adb shell input keyevent MOVE_END; adb shell input keyevent DEL; adb shell input text 31; sleep 2
adb shell input keyevent BACK; sleep 1; tap Home; wait_for "Left to spend"; echo "ok: the budget follows a new start day"
tap Settings; adb shell input swipe 500 1700 500 400 300; wait_for "You have version $VERSION"
adb shell cmd uimode night yes; sleep 1; tap Home; shot 10-dark; tap Trends; shot 22-trends-dark
echo "All emulator checks passed" | tee out/result.txt
