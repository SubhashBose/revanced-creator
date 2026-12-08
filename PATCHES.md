# Patch choices (ReVanced → Morphe)

Patch bundles used by `patch.sh`:

| App | Bundle | Supported versions (Dec 2026) |
|---|---|---|
| YouTube | [MorpheApp/morphe-patches](https://github.com/MorpheApp/morphe-patches) | 21.35.448, 21.30.216, 21.28.208, 21.23.492, 20.26.46 |
| YouTube Music | [MorpheApp/morphe-patches](https://github.com/MorpheApp/morphe-patches) | 9.35.54, 9.30.53, 9.15.51 |
| Google Photos | [RookieEnough/De-Vanced](https://github.com/RookieEnough/De-Vanced) (community bundle) | 7.92.0.977185651, 7.80.0.929302933 |

Check the current list with:

```sh
java -jar morphe-desktop-*-all.jar list-versions --patches <bundle>.mpp -f <package>
java -jar morphe-desktop-*-all.jar list-patches --patches <bundle>.mpp -f <package> --with-options
```

Unlike older ReVanced, almost every Morphe "Hide …" / feature patch only adds a
setting that is **off** until you turn it on in the app. Disabling such a patch
only removes the setting from the menu.

`patch.sh` stops with an error when an `-e`/`-d` name is not in the bundle (Morphe
itself ignores unknown names), so a renamed patch is noticed instead of silently
coming back.

## YouTube: patches disabled before, and what they map to

| ReVanced (old CI) | Morphe | Now |
|---|---|---|
| Theme (`-d` normal, `-e` black) | Theme | `-d` normal; black: `-e` with `darkThemeColor=@android:color/black` |
| Custom branding (`customName`, `customIcon`) | Custom branding (same option keys) | enabled; icon files copied to `morphe_adaptive_*_custom.png` |
| External downloads | Downloads (also adds in-app download) | disabled |
| Hide autoplay button, Hide captions button, Hide player buttons | Hide player overlay buttons (one patch for all of them, plus cast button) | disabled |
| Hide endscreen cards | Hide end screen cards | disabled |
| Hide info cards | Hide info cards | disabled |
| Hide video action buttons | Hide video action buttons | disabled |
| Disable Shorts on startup | Disable Shorts resuming on startup | disabled |
| Hide Shorts components | Hide Shorts components | disabled |
| Hide timestamp | Hide timestamp | disabled |
| Wide searchbar | Wide search bar | disabled |
| Enable debugging (`patch.sh`) | Enable debugging | disabled |
| Hide album cards, Hide breaking news shelf, Hide filter bar, Hide email address | part of **Hide layout components** (covers many more items) | kept: disabling would remove all its other settings |
| Hide seekbar, Disable fine scrubbing / precise seeking gesture, Enable slide to seek | part of **Seekbar** (also seekbar thumbnails, tap to seek, live-stream seeking) | kept |
| Restore old video quality menu | part of **Video quality** (also default quality) | kept |
| Announcements | no Morphe equivalent | — |
| Spoof client (`-e`) | Spoof video streams | enabled by default |

## YouTube Music and Google Photos

Same as before: bundle defaults.

* Music: all default patches (Hide ads, SponsorBlock, Return YouTube Dislike,
  Discord Rich Presence, Scrobbling, Downloads, …).
* Photos (De-Vanced): GmsCore support, Spoof features (Pixel unlimited backup),
  Fix selected account persistence. Off by default: Enable DCIM folders backup control,
  Clone app.

## Installing

Morphe builds use new package names (`app.morphe.android.youtube`,
`app.morphe.android.apps.youtube.music`), so they install next to the old
ReVanced apps instead of updating them. They need GmsCore; the CI ships
[MicroG-RE](https://github.com/MorpheApp/MicroG-RE) (`app.revanced.android.gms`,
so an installed ReVanced GmsCore keeps working too).
