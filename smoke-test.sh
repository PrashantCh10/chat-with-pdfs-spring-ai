#!/usr/bin/env bash
# Checks the running app end to end: uploads, page numbers, no duplicates, scanned PDFs, filters, "I don't know".
# Usage: ./smoke-test.sh   (while the app is running on localhost:8080)
set -u
BASE=${BASE:-http://localhost:8080}
cd "$(dirname "$0")/samples"
pass=0; fail=0
check() { # name, actual, expected text (case-insensitive)
  if echo "$2" | grep -qi -- "$3"; then echo "PASS  $1"; pass=$((pass+1)); else echo "FAIL  $1"; echo "      got: $2"; fail=$((fail+1)); fi
}
ask() { curl -s -G "$BASE/ask" --data-urlencode "question=$1" ${2:+--data-urlencode "file=$2"}; }

check "upload manual"            "$(curl -s -F file=@barista-one-manual.pdf $BASE/documents)" '"pages":8'
check "upload care plan"         "$(curl -s -F file=@care-plan.pdf $BASE/documents)" '"pages":2'
before=$(curl -s -F file=@barista-one-manual.pdf $BASE/documents)
check "upload again = same chunks (no duplicates)" "$before" '"chunks":8'
check "scanned PDF is refused"   "$(curl -s -w ' %{http_code}' -F file=@scanned-receipt.pdf $BASE/documents)" 'scanned PDF.* 422'

r=$(ask "My machine shows E04. What should I do?")
check "E04 -> descaling"         "$r" 'descal'
check "E04 -> page 6"            "$r" '"page":6'
r=$(ask "Can I descale the machine with vinegar?")
check "vinegar -> no"            "$r" '"answer":"No'
check "vinegar -> page 5"        "$r" '"page":5'
r=$(ask "How long is the warranty?")
check "warranty -> 2 years"      "$r" '2.year'
r=$(ask "What does the care plan include?" care-plan.pdf)
check "filter -> only care plan" "$r" '"sources":\[{"file":"care-plan.pdf"'
check "unknown -> I don't know"  "$(ask "Do you sell tea?")" "couldn't find"

echo; echo "$pass passed, $fail failed"; [ "$fail" -eq 0 ]
