#!/usr/bin/env bash
# Runs the app on an emulator with made-up bank messages. Used by CI.
set -Eeuo pipefail
trap 'echo "::error::Failed at line $LINENO" >&2' ERR
APP=io.github.sayururehan.wally
mkdir -p out

shot() { sleep 2; adb exec-out screencap -p > "out/$1.png"; }
screen() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true; adb shell cat /sdcard/ui.xml; }
wait_for() {
  for _ in $(seq 20); do if screen | grep -qF "$1"; then return; fi; sleep 1; done
  echo "::error::Never saw on screen: $1"; screen | grep -oE 'text="[^"]+"' | head -60; adb logcat -d -t 200 '*:E'; shot failure; exit 1
}
tap() {
  local b; b=$(screen | tr '>' '\n' | grep -F "text=\"$1\"" | tail -1 | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | tr '\n' ' ')
  # shellcheck disable=SC2086
  set -- $b; adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2)); sleep 1
}
sms() { # days ago, body
  local ms=$(( ($(date +%s) - $1 * 86400) * 1000 ))
echo "INSERT INTO sms(address,date,date_sent,read,type,body) VALUES('COMBANK',$ms,$ms,1,1,'$2');"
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
for _ in $(seq 20); do [ "$(version)" = versionName=0.1.1 ] && break; sleep 1; done
version; cat out/selfupdate.txt
test "$(version)" = versionName=0.1.1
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
  p 3 "NETFLIX.COM" "USD 9.99"
  p 4 "LAKMAL PHARMACY COLOMBO 03 LK" "LKR 1,275.00"
  p 5 "ZEBRA HOLDINGS LK" "LKR 990.00"
  p 6 "UBER *TRIP HELP.UBER.COM" "LKR 1,180.00"
  p 31 "KEELLS SUPER NUGEGODA LK" "LKR 12,000.00"
  p 35 "DARAZ COLOMBO LK" "LKR 4,500.00"
  sms 2 "Dear Cardholder, Withdrawal at KOLLUPITIYA BRANCH for LKR 5,000.00 on $(D 2) 09:00 AM has been authorised on your debit card ending #1234"
  sms 1 "Dear Cardholder, Purchase at DARAZ for LKR 99,000.00 on $(D 1) 10:00 AM has been declined on your debit card ending #1234"
  sms 1 "482913 is your OTP for purchase of LKR 77,000.00 at DARAZ. Do not share."
  sms 3 "Bill settlement LKR 2,300.00 processed ref 88213"
} > out/seed.sql
adb push out/seed.sql /data/local/tmp/seed.sql
SMSDB=/data/user/0/com.android.providers.telephony/databases/mmssms.db
adb shell content query --uri content://sms/inbox --projection _id || true # Makes Android create the database.
adb shell "sqlite3 $SMSDB < /data/local/tmp/seed.sql"
N=$(adb shell "sqlite3 $SMSDB 'SELECT count(*) FROM sms WHERE type=1'" | tr -d '\r')
echo "Messages in the inbox: $N"; test "$N" = 14
adb shell content query --uri content://sms/inbox --projection address:date | tail -2

echo "== First start"
adb install out/old.apk
adb shell am start -W -n $APP/.MainActivity
wait_for "Allow SMS access"; shot 1-welcome
adb shell pm grant $APP android.permission.READ_SMS
adb shell pm grant $APP android.permission.RECEIVE_SMS
adb shell am force-stop $APP; adb shell am start -W -n $APP/.MainActivity
wait_for "1 bank message needs a look"; shot 2-home
adb shell input swipe 500 1800 500 500 400; shot 3-home-lower
tap Transactions; wait_for "Uber Eats"; wait_for "Declined"; shot 4-transactions
if screen | grep -q '77,000'; then echo "::error::A one-time code was recorded"; exit 1; fi

echo "== Teach it a category"
adb shell input swipe 500 1700 500 700 400; sleep 1
tap "Zebra Holdings"; wait_for "Leave out of my spending"; tap "Shopping"; wait_for "Do this for every"; shot 5-edit
tap "Save"; tap "Settings"; wait_for "You have version 0.1.0"; shot 6-settings
tap "Home"; wait_for "Spent"
TOTAL=$(screen | grep -oE 'text="Rs [0-9,]+"' | head -1); echo "Total before update: $TOTAL"

echo "== A message arrives while the app is closed"
adb shell input keyevent HOME; sleep 2
adb shell "kill -9 \$(pidof $APP)"; sleep 1
if adb shell pidof $APP; then echo "::error::Wally is still running"; exit 1; fi; echo "Wally isn't running"
adb emu sms send COMBANK "Dear Cardholder, Purchase at LIVE TEST CAFE for LKR 100.00 on $(D 0) 06:20 AM has been authorised on your debit card ending #1234."
sleep 6
count() { adb shell "sqlite3 /data/data/$APP/databases/wally.db \"SELECT count(*) FROM txn WHERE merchant='Live Test Cafe'\"" | tr -d '\r'; }
echo "Recorded before opening the app: $(count)"; test "$(count)" = 1
adb shell am start -W -n $APP/.MainActivity; sleep 4
echo "Recorded after the inbox scan too: $(count)"; test "$(count)" = 1
tap Home; wait_for "Spent"; TOTAL=$(screen | grep -oE 'text="Rs [0-9,]+"' | head -1); echo "Total with live message: $TOTAL"

echo "== Install the newer version over the old one"
adb install -r out/new.apk
adb shell am start -W -n $APP/.MainActivity
wait_for "Spent"; AFTER=$(screen | grep -oE 'text="Rs [0-9,]+"' | head -1)
echo "Total after update: $AFTER"; test "$TOTAL" = "$AFTER"
tap Settings; wait_for "You have version 0.1.1"
adb shell cmd uimode night yes; tap Home; shot 7-dark
echo "All emulator checks passed" | tee out/result.txt
