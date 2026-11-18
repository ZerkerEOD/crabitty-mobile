#!/usr/bin/env bash
# App-store wording guard for the mobile sources (mobile.md 16, item 2; ADR 0001 item 11;
# Apple App Store Review Guideline 3.1.1). Run by `just wording-guard` and `just ci`.
#
# Nothing the app ships may name keys for access, supporters, tiers, prices, purchases,
# subscriptions, donations or sponsors. Scanned (shipped sources only; tests do not ship):
#   - every Kotlin and Swift string literal (android/, ios/, bindings/), found by a small
#     tokenizer: plain, multi-line ("""...""") and Swift raw (#"..."#) strings; comments and
#     Kotlin character literals are skipped
#   - Android resource strings: the text of every element in res/values*/*.xml
#   - Localizable.strings / InfoPlist.strings (*.strings) and string catalogs (*.xcstrings)
#   - Info.plist string values
#   - store metadata drafts in store/ (every line), when that directory exists
# Words: the Rust repository's list (its scripts/wording-guard.sh; checked below to be
# identical when that repository is beside this one), plus `key` next to `access`,
# `licence`/`license` or `activation`. A literal that is exactly one of the Rust guard's
# allowed protocol identifiers is not wording.
#
# Positive control (16, item 3): every planted fixture in scripts/wording-guard-fixtures/
# planted/ must be flagged and the clean fixture must pass, before the repository is scanned.
#
# What it cannot see (16, item 4): text assembled at run time, Kotlin string templates with
# nested quotes (the tokenizer may misread the rest of that line), text inside images and
# binary assets, text from daemons and services (sanitised and fixed-text rules apply).
set -euo pipefail
. "$(dirname "$0")/lib.sh"

words='supporter|tier|price|pricing|purchase|subscribe|subscription|upgrade to|patreon|license key|donate|donation|sponsor|premium'
allowed='^(Subscribe|Unsubscribe|EventsSubscribe|subscribe|session\.subscribe|events2?\.subscribe|terminal2\.subscribe|%subscription-changed|no .:. in %subscription-changed)$'
keyrule='(?<![a-z])(?:access|licen[cs]e|activation)[\s_-]*key(?![a-z])|(?<![a-z])key[\s_-]*(?:access|licen[cs]e|activation)(?![a-z])'

# Both guards must agree: compare with the Rust repository's list when it is present.
rust_guard="$RUST_REPO/scripts/wording-guard.sh"
if [ -f "$rust_guard" ]; then
    for var in words allowed; do
        theirs=$(sed -n "s/^$var='\(.*\)'\$/\1/p" "$rust_guard" | head -n 1)
        ours=${!var}
        if [ "$theirs" != "$ours" ]; then
            echo "wording guard: \$$var differs from $rust_guard"
            echo "  ours:   $ours"
            echo "  theirs: $theirs"
            exit 1
        fi
    done
else
    echo "wording guard: $rust_guard not found; word list not compared"
fi

# scan FILE...: prints `file:line: "literal"` for every hit.
scan() {
    [ $# -gt 0 ] || return 0
    WORDS="$words" ALLOWED="$allowed" KEYRULE="$keyrule" perl -0777 -ne '
        my ($w, $ok, $kr) = ($ENV{WORDS}, $ENV{ALLOWED}, $ENV{KEYRULE});
        my $file = $ARGV;
        my $text = $_;
        my @lits;   # [offset, literal]
        my $kind = $file =~ /\.(kt|swift)$/ ? "code"
                 : $file =~ /\.xcstrings$/ ? "json"
                 : $file =~ /\.strings$/ ? "strings"
                 : $file =~ /(^|\/)Info\.plist$/ ? "plist"
                 : $file =~ /\.xml$/ ? "xml"
                 : "text";
        if ($kind eq "code") {
            while ($text =~ /\G(?:
                \/\/[^\n]*
              | \/\*.*?\*\/
              | (\#+)"(?<raw>.*?)"\1
              | """(?<ml>.*?)"""
              | "(?<str>(?:[^"\\\n]|\\.)*)"
              | \x27(?:[^\x27\\\n]|\\[^\x27\n]{1,10})\x27
              | [A-Za-z_][A-Za-z0-9_]*
              | .
            )/gsx) {
                my $lit = $+{raw} // $+{ml} // $+{str};
                push @lits, [$-[0], $lit] if defined $lit;
            }
        } elsif ($kind eq "json" || $kind eq "strings") {
            while ($text =~ /\G(?:
                \/\/[^\n]*
              | \/\*.*?\*\/
              | "(?<str>(?:[^"\\]|\\.)*)"
              | .
            )/gsx) {
                push @lits, [$-[0], $+{str}] if defined $+{str};
            }
        } elsif ($kind eq "plist") {
            (my $t = $text) =~ s/<!--.*?-->/" " x length($&)/gse;
            while ($t =~ /<string>([^<]*)<\/string>/g) { push @lits, [$-[1], $1]; }
        } elsif ($kind eq "xml") {
            (my $t = $text) =~ s/<!--.*?-->/" " x length($&)/gse;
            while ($t =~ />([^<]+)</g) { push @lits, [$-[1], $1]; }
        } else {
            while ($text =~ /([^\n]+)/g) { push @lits, [$-[1], $1]; }
        }
        for my $l (@lits) {
            my ($off, $lit) = @$l;
            next if $lit =~ /$ok/;
            if ($lit =~ /(^|[^a-z])($w)/i || $lit =~ /$kr/i) {
                my $line = 1 + (substr($text, 0, $off) =~ tr/\n//);
                (my $show = $lit) =~ s/\s+/ /g;
                print "$file:$line: \"$show\"\n";
            }
        }' "$@"
}

# Positive control.
fixtures="$ROOT/scripts/wording-guard-fixtures"
missed=0
while IFS= read -r -d '' f; do
    if [ -z "$(scan "$f")" ]; then
        echo "wording guard: positive control not flagged: ${f#"$ROOT"/}"
        missed=1
    fi
done < <(find "$fixtures/planted" -type f -print0)
clean=()
while IFS= read -r -d '' f; do clean+=("$f"); done < <(find "$fixtures/clean" -type f -print0)
clean_hits=$(scan "${clean[@]}")
if [ -n "$clean_hits" ]; then
    echo "$clean_hits"
    echo "wording guard: the clean fixture was flagged"
    missed=1
fi
[ "$missed" -eq 0 ] || exit 1

# The repository's shipped sources.
files=()
while IFS= read -r -d '' f; do files+=("$f"); done < <(
    cd "$ROOT" && find . \
        \( -name .git -o -name build -o -name .gradle -o -name .kotlin -o -name .idea \
           -o -name DerivedData -o -name '*.xcframework' -o -name '*.xcodeproj' \
           -o -path ./scripts/wording-guard-fixtures -o -path ./android/app/src/test \
           -o -path ./android/app/src/androidTest -o -path ./android/core/src/test \
           -o -path ./android/core/src/androidTest -o -path ./ios/AppTests -o -path ./ios/AppUITests \) -prune \
        -o -type f \( -name '*.kt' -o -name '*.swift' -o -name '*.strings' -o -name '*.xcstrings' \
           -o -name Info.plist -o -path '*/res/values*/*.xml' -o -path './store/*' \) -print0)
hits=$(cd "$ROOT" && scan "${files[@]}")
if [ -n "$hits" ]; then
    echo "$hits"
    echo 'key, supporter, tier, price or purchase wording in a file the app ships (mobile.md 16)'
    exit 1
fi
echo "wording guard ok (${#files[@]} files; positive control flagged $(find "$fixtures/planted" -type f | wc -l) planted fixtures)"
