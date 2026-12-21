#!/bin/bash
# Host only: bin/lp-subnet on made-up dex and odex files (dex_fake.py: no firmware needed), with the unit's hd, and with
# both its grep -b (the offset of the line a match is on) and GNU grep's (the match's own). The tool needs mksh's print,
# so it runs in mksh, or in $EWF_SH.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
LP=$ROOT/bin/lp-subnet
FAKE=$ROOT/native/tests/dex_fake.py
SH=${EWF_SH:-mksh}
case $SH in bash|*/bash) SH=mksh ;; esac
command -v "$SH" > /dev/null || { echo "lp_subnet_test: needs mksh (the unit's shell)"; exit 1; }
W=$(mktemp -d)
trap 'rm -rf "$W"' EXIT
mkdir -p "$W/bin" "$W/toolbox"
printf '#!/bin/sh\nexec python3 -I "%s" hd "$@"\n' "$FAKE" > "$W/bin/hd"
printf '#!/bin/sh\n[ "$1" = -abo ] && [ "$2" = -F ] && exec python3 -I "%s" grep-b "$3" "$4"\nexec %s "$@"\n' \
    "$FAKE" "$(command -v grep)" > "$W/toolbox/grep"
chmod +x "$W/bin/hd" "$W/toolbox/grep"
fail=0
check() { if eval "$2"; then echo "ok: $1"; else echo "FAIL: $1"; fail=1; fi; }
make() { python3 -I "$FAKE" make "$@"; }
dex() { python3 -I "$FAKE" check "$1"; }
has() { dex "$1" | grep -qx -- "$2"; }
# kind in out: the tool's exit code
lp() { local rc=0; (cd "$W" && "$SH" "$LP" "$@" > "$W/lp.out" 2>&1) || rc=$?; echo $rc; }
# the bytes that changed, apart from the checksum's (odex: dex at 40, checksum at 48-51)
changed() { python3 -I "$FAKE" diff "$1" "$2" | grep -vxE "$3" || true; }

# What the unit has, with neighbours on both sides. Ten-letter strings start with "\n" (their length), so the unit's
# grep -b points before the match. A longer string holding the address is not the address.
FW="0123456789 16m 192.168.0.1 192.168.49.1 192.168.49.2 192.168.49.254 abcdefghij http://192.168.0.1/x wlan0"
SVC="1800 192.168.0.2 192.168.0.254 192.168.42.129 192.168.43.1 192.168.43.10 abcdefghij wlan0"
for g in toolbox gnu; do
    if [ $g = toolbox ]; then export PATH=$W/toolbox:$W/bin:$PATH; else export PATH=$W/bin:${PATH#"$W/toolbox:$W/bin:"}; fi
    make "$W/fw.odex" --odex $FW
    make "$W/svc.odex" --odex $SVC
    make "$W/svc.dex" $SVC
    rm -f "$W"/*.out.odex "$W"/*.out.dex

    check "$g grep, ap: framework.odex changed (exit 0)" '[ "$(lp ap fw.odex fw.out.odex)" = 0 ]'
    check "$g grep, ap: the AP address is 192.168.3.1, checksum valid, strings sorted" \
        'dex "$W/fw.out.odex" | grep -qx ok && has "$W/fw.out.odex" 192.168.3.1 && ! has "$W/fw.out.odex" 192.168.0.1'
    check "$g grep, ap: a longer string with the address in it is left alone" 'has "$W/fw.out.odex" "http://192.168.0.1/x"'
    check "$g grep, ap: one byte changed besides the checksum" '[ "$(changed "$W/fw.odex" "$W/fw.out.odex" "4[89]|5[01]" | grep -c .)" = 1 ]'
    check "$g grep, ap: run again on its own output: already done (exit 10, no output)" \
        '[ "$(lp ap fw.out.odex fw2.out.odex)" = 10 ] && [ ! -e "$W/fw2.out.odex" ] && grep -q "already 192.168.3.0/24" "$W/lp.out"'

    check "$g grep, dhcp: services.odex changed (exit 0)" '[ "$(lp dhcp svc.odex svc.out.odex)" = 0 ]'
    check "$g grep, dhcp: the range is 192.168.3.2 to 192.168.3.254, checksum valid, strings sorted" \
        'dex "$W/svc.out.odex" | grep -qx ok && has "$W/svc.out.odex" 192.168.3.2 && has "$W/svc.out.odex" 192.168.3.254 &&
         ! has "$W/svc.out.odex" 192.168.0.2 && ! has "$W/svc.out.odex" 192.168.0.254 && has "$W/svc.out.odex" 192.168.42.129'
    check "$g grep, dhcp: two bytes changed besides the checksum" '[ "$(changed "$W/svc.odex" "$W/svc.out.odex" "4[89]|5[01]" | grep -c .)" = 2 ]'
    check "$g grep, dhcp: a plain dex (no odex header) too" \
        '[ "$(lp dhcp svc.dex svc.out.dex)" = 0 ] && dex "$W/svc.out.dex" | grep -qx ok && has "$W/svc.out.dex" 192.168.3.254'
    check "$g grep, dhcp: already done (exit 10)" '[ "$(lp dhcp svc.out.odex svc2.out.odex)" = 10 ] && [ ! -e "$W/svc2.out.odex" ]'
done

make "$W/aosp.odex" --odex 192.168.42.129 192.168.43.1 192.168.43.254 wlan0
check "a build without these addresses: nothing to change (exit 10)" '[ "$(lp ap aosp.odex a.out.odex)" = 10 ] && [ "$(lp dhcp aosp.odex a.out.odex)" = 10 ] && [ ! -e "$W/a.out.odex" ]'
make "$W/inside.odex" --odex "http://192.168.0.1/x" wlan0
check "the address only inside a longer string: nothing to change (exit 10)" '[ "$(lp ap inside.odex i.out.odex)" = 10 ]'
make "$W/both.odex" --odex 192.168.0.1 192.168.3.1
check "old and new address both there: refused (exit 1, no output)" '[ "$(lp ap both.odex b.out.odex)" = 1 ] && [ ! -e "$W/b.out.odex" ] && grep -q "has both" "$W/lp.out"'
make "$W/part.odex" --odex 192.168.0.2 wlan0
check "only half of the DHCP range: refused (exit 1)" '[ "$(lp dhcp part.odex p.out.odex)" = 1 ] && grep -q "only part" "$W/lp.out"'
check "an unknown kind: refused (exit 1)" '[ "$(lp usb part.odex p.out.odex)" = 1 ]'
printf 'not a dex\013192.168.0.1\0' > "$W/junk" # the address as a dex would hold it, in a file that is no dex
check "not a dex: refused (exit 1)" '[ "$(lp ap junk j.out)" = 1 ] && [ ! -e "$W/j.out" ]'
[ $fail = 0 ] && echo "lp_subnet_test: PASS" || { echo "lp_subnet_test: FAIL"; exit 1; }
