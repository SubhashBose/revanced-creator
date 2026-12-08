#!/usr/bin/env bash
#---------------------------------------------------------------#
#  morphe-creator: patch apps with Morphe CLI + Morphe patches  #
#---------------------------------------------------------------#
#  deps: bash, curl, jq, java (21+); javac for default settings #
#---------------------------------------------------------------#
#
# Settings (all optional, pass as environment variables):
#
#   what_to_patch     youtube (default) | youtube-music | google-photos | reddit | custom
#   apk_version       stock app version to patch. Default: the newest version that is both
#                     supported by the patches and uploaded to the stock APK release.
#   apk_filename      local stock APK (.apk/.apkm/.xapk/.apks). Required for "custom";
#                     for other apps it skips the download and the version lookup.
#   apk_repo          GitHub repo whose releases hold the stock APKs, one release per app,
#                     tagged with the app name (youtube, youtube-music, google-photos).
#                     Default: $GITHUB_REPOSITORY or SubhashBose/revanced-creator
#   patches_repo      GitHub repo with the .mpp patches bundle, or a local .mpp file.
#                     Default: MorpheApp/morphe-patches (RookieEnough/De-Vanced for google-photos)
#   patches_tag       release tag of patches_repo to use. Default: latest release
#   cli_tag           release tag of MorpheApp/morphe-desktop to use. Default: latest release
#   force             1 = patch even if apk_version is not supported by the patches
#   output_name       the <name> in the output file name morphe-<name>-<version>.apk
#                     Default: what_to_patch
#   output_apk        output file name. Default: morphe-<output_name>-<version>.apk
#   additional_args   extra Morphe CLI "patch" arguments, e.g.
#                     "-d 'Hide ads' -e 'Custom branding' -OcustomName='My app'"
#   defaults_file     in-app setting defaults (key = value per line), applied by the
#                     "Default settings" patch in custom-patches/ (needs a JDK to build it).
#                     Default: default-settings/<what_to_patch>.txt next to this script, if
#                     it exists. "none" turns it off.
#   app_name          launcher name, set by the "Custom app name" patch in custom-patches/
#                     (for apps whose bundle has no "Custom branding" patch, e.g. google-photos)
#   GITHUB_TOKEN      optional, avoids GitHub API rate limits
#   MORPHE_DATA_DIR   Morphe data folder (keystore, temp files). Default: ./morphe-data

set -eo pipefail

RED='\033[0;31m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m'

out() { printf '%b\n' "$*"; }
die() { out "${RED}$*${NC}" >&2; exit 1; }

need() { command -v "$1" >/dev/null || die "$1 is required, exiting!"; }

gh_api() {
    curl -fsSL --retry 3 \
        -H 'Accept: application/vnd.github+json' \
        ${GITHUB_TOKEN:+-H "Authorization: Bearer $GITHUB_TOKEN"} \
        "https://api.github.com/$1"
}

download() { # <url> <file>
    out "${BLUE}downloading $2${NC}"
    local progress=-sS
    [ -t 2 ] && progress=--progress-bar
    curl -fL --retry 3 "$progress" -o "$2.part" "$1" && mv "$2.part" "$2"
}

# Morphe silently ignores unknown patch names in -e/-d, so check them here:
# a renamed patch would otherwise quietly stay enabled (or disabled).
check_patch_names() {
    local names arg next="" bad=()
    names=$(morphe list-patches --patches "$patches_file" ${package:+-f "$package"} 2>&1 |
        sed -n 's/^Name: //p')
    for arg in "${extra_args[@]}"; do
        if [ -n "$next" ]; then
            next=""
            grep -qxF -- "$arg" <<<"$names" || bad+=("$arg")
            continue
        fi
        case "$arg" in
            -e | -d | --enable | --disable) next=1 ;;
            --enable=* | --disable=*) grep -qxF -- "${arg#*=}" <<<"$names" || bad+=("${arg#*=}") ;;
        esac
    done
    if [ "${#bad[@]}" -gt 0 ]; then
        out "${RED}these patches are not in $patches_repo $patches_tag:${NC}"
        printf '  %s\n' "${bad[@]}" >&2
        die "fix the -e/-d names in additional_args (see: java -jar $cli_file list-patches --patches $patches_file -f $package), exiting!"
    fi
}

# release_asset <repo> <tag|""> <jq regex>  ->  prints "<tag> <asset name> <download url>"
release_asset() {
    local path="releases/latest"
    [ -n "$2" ] && path="releases/tags/$2"
    gh_api "repos/$1/$path" | jq -r --arg re "$3" \
        '. as $r | [.assets[] | select(.name | test($re))][0] | select(. != null) | "\($r.tag_name) \(.name) \(.browser_download_url)"'
}

morphe() { java -jar "$cli_file" "$@"; }

main() {
    : "${what_to_patch:=youtube}"
    : "${apk_repo:=${GITHUB_REPOSITORY:-SubhashBose/revanced-creator}}"
    : "${force:=0}"
    : "${MORPHE_DATA_DIR:=$PWD/morphe-data}"
    export MORPHE_DATA_DIR

    need curl
    need jq
    need java
    java_major=$(java -version 2>&1 | awk -F'"' '/version/ {split($2, v, "."); print (v[1] == 1 ? v[2] : v[1]); exit}')
    [ "${java_major:-0}" -ge 21 ] || die "java 21 or newer is required, found ${java_major:-none}, exiting!"
    out "${YELLOW}java version $java_major found${NC}"

    case "$what_to_patch" in
        youtube)       package=com.google.android.youtube;            apk_prefix=YouTube ;;
        youtube-music) package=com.google.android.apps.youtube.music; apk_prefix=YouTube-Music ;;
        google-photos) package=com.google.android.apps.photos;        apk_prefix=Google-Photos
                       : "${patches_repo:=RookieEnough/De-Vanced}" ;;
        reddit)        package=com.reddit.frontpage;                  apk_prefix=Reddit ;;
        custom)        package= ;;
        *)             die "'$what_to_patch' is not supported, exiting!" ;;
    esac
    : "${patches_repo:=MorpheApp/morphe-patches}"

    ## Morphe CLI
    read -r cli_tag cli_name cli_url < <(release_asset MorpheApp/morphe-desktop "$cli_tag" '-all\.jar$') ||
        die "getting Morphe CLI release info failed, exiting!"
    [ -n "$cli_url" ] || die "no Morphe CLI jar found in MorpheApp/morphe-desktop ${cli_tag:-latest}, exiting!"
    cli_file=$cli_name
    [ -f "$cli_file" ] || download "$cli_url" "$cli_file"

    ## patches bundle
    if [ -f "$patches_repo" ]; then
        patches_file=$patches_repo
        patches_tag=local
    else
        read -r patches_tag patches_name patches_url < <(release_asset "$patches_repo" "$patches_tag" '\.mpp$') ||
            die "getting patches release info from $patches_repo failed, exiting!"
        [ -n "$patches_url" ] || die "no .mpp file found in $patches_repo ${patches_tag:-latest}, exiting!"
        patches_file="${patches_repo//\//_}-${patches_tag}.mpp"
        [ -f "$patches_file" ] || download "$patches_url" "$patches_file"
    fi

    out "${YELLOW}morphe cli     : $cli_tag ($cli_file)${NC}"
    out "${YELLOW}patches        : $patches_repo $patches_tag ($patches_file)${NC}"

    ## stock apk
    if [ "$what_to_patch" = custom ] || { [ -n "$apk_filename" ] && [ -f "$apk_filename" ]; }; then
        [ -n "$apk_filename" ] || die "please set apk_filename to the apk to patch, exiting!"
        [ -f "$apk_filename" ] || die "$apk_filename does not exist, exiting!"
        [ -n "$apk_version" ] || apk_version=$(basename "$apk_filename" | grep -oE '[0-9]+(\.[0-9]+)+' | head -1)
        [ -n "$apk_version" ] || apk_version=custom
        out "${YELLOW}local apk      : $apk_filename${NC}"
    else
        # versions the patches support, best first
        supported=()
        while read -r v; do supported+=("$v"); done < <(
            morphe list-versions --patches "$patches_file" -f "$package" 2>&1 | awk '/^\t[0-9]/ {print $1}')
        [ "${#supported[@]}" -gt 0 ] || die "the patches support no version of $package, exiting!"
        out "${YELLOW}supported      : ${supported[*]}${NC}"

        # stock apks uploaded to $apk_repo, release tag = $what_to_patch
        assets=$(gh_api "repos/$apk_repo/releases/tags/$what_to_patch" |
            jq -r '.assets[] | "\(.name) \(.browser_download_url)"') ||
            die "getting stock apks from $apk_repo release '$what_to_patch' failed, exiting!"
        asset_for() { # <version> -> "<name> <url>"
            awk -v p="$apk_prefix-$1." '
                index($1, p) == 1 && $1 ~ /\.(apk|apkm|xapk|apks)$/ { print; exit }' <<<"$assets"
        }
        available=$(awk -v p="$apk_prefix-" 'index($1, p) == 1 && $1 ~ /\.(apk|apkm|xapk|apks)$/ {
                n = substr($1, length(p) + 1); sub(/\.[a-z]+$/, "", n); print n }' <<<"$assets" | sort -uV)

        if [ -z "$apk_version" ]; then
            for v in "${supported[@]}"; do
                [ -n "$(asset_for "$v")" ] && { apk_version=$v; break; }
            done
            if [ -z "$apk_version" ]; then
                out "${RED}none of the supported $what_to_patch versions is uploaded to https://github.com/$apk_repo/releases/tag/$what_to_patch${NC}"
                out "${RED}  supported : ${supported[*]}${NC}"
                out "${RED}  uploaded  : $(echo $available)${NC}"
                out "${RED}upload $apk_prefix-${supported[0]}.apk (or .apkm) there, or run with force=1 to patch the newest uploaded one${NC}"
                [ "$force" = 1 ] || exit 1
                apk_version=$(tail -n1 <<<"$available")
                [ -n "$apk_version" ] || die "no $what_to_patch apk uploaded at all, exiting!"
            fi
        fi

        if ! printf '%s\n' "${supported[@]}" | grep -qxF "$apk_version"; then
            [ "$force" = 1 ] || die "$what_to_patch $apk_version is not supported by $patches_repo $patches_tag (supported: ${supported[*]}); set force=1 to patch anyway, exiting!"
            out "${RED}$what_to_patch $apk_version is not supported by the patches, patching anyway (force=1)${NC}"
            force_args=(--force)
        fi

        read -r apk_name apk_url < <(asset_for "$apk_version") ||
            die "$apk_prefix-$apk_version is not uploaded to $apk_repo release '$what_to_patch', exiting!"
        apk_filename=$apk_name
        [ -f "$apk_filename" ] || download "$apk_url" "$apk_filename"
    fi
    out "${YELLOW}$what_to_patch version to be patched : $apk_version${NC}"

    : "${output_apk:=morphe-${output_name:-$what_to_patch}-${apk_version}.apk}"

    # additional_args is a shell-quoted string, e.g. "-d 'Hide ads' -OcustomName='YouTube Premium'"
    eval "extra_args=($additional_args)"
    check_patch_names

    ## custom patches bundle (custom-patches/): "Default settings" and "Custom app name"
    custom_args=()
    script_dir=$(cd "$(dirname "${BASH_SOURCE[0]}")" 2>/dev/null && pwd || true)
    if [ -z "$defaults_file" ] && [ -f "$script_dir/default-settings/$what_to_patch.txt" ]; then
        defaults_file=$script_dir/default-settings/$what_to_patch.txt
    fi
    [ "$defaults_file" = none ] && defaults_file=
    if [ -n "$defaults_file" ]; then
        [ -f "$defaults_file" ] || die "defaults_file $defaults_file does not exist, exiting!"
        out "${YELLOW}setting defaults : $defaults_file${NC}"
        custom_args+=(-e "Default settings"
            "-OdefaultsFile=$(cd "$(dirname "$defaults_file")" && pwd)/$(basename "$defaults_file")")
    fi
    if [ -n "$app_name" ]; then
        out "${YELLOW}app name         : $app_name${NC}"
        custom_args+=(-e "Custom app name" "-OappName=$app_name")
    fi
    if [ "${#custom_args[@]}" -gt 0 ]; then
        [ -x "$script_dir/custom-patches/build.sh" ] ||
            die "custom-patches/build.sh not found next to patch.sh, needed for defaults_file/app_name, exiting!"
        "$script_dir/custom-patches/build.sh" "$cli_file" custom-patches.mpp >/dev/null ||
            die "building custom-patches failed, exiting!"
        custom_args=(--patches custom-patches.mpp "${custom_args[@]}")
    fi

    out "${BLUE}patching started, it may take a while please be patient${NC}"
    # -e/-d/-O apply to the bundle given before them, so they go after its -p
    morphe patch \
        --patches "$patches_file" \
        "${force_args[@]}" \
        "${extra_args[@]}" \
        "${custom_args[@]}" \
        --out "$output_apk" \
        "$apk_filename"

    [ -f "$output_apk" ] || die "patching failed, $output_apk was not created!"
    out "${BLUE}done: $output_apk${NC}"
}

main "$@"

# vim: set sw=4 sts=4 ft=sh:
