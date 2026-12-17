# Overgrown

Overgrown is a free, open-source Android app that tells you when and how much to water each plant, and when to protect it from the weather. It works from care data for the species, the plant's pot, place and light, the local weather, and your own feedback. It runs on the phone. There is no account, no server, no analytics and no ads.

## Status

In development. Not released yet.

## Building

You need JDK 21 and the Android SDK with platforms 37 and 37.1 and build tools 36.0.0.

```
git clone https://github.com/stcksmsh/overgrown.git
cd overgrown
git submodule update --init
./gradlew build
```

The care database lives in a separate repository, `overgrown-data`, included as a git submodule. That repository is private for now, and the build needs it, so a build without access to it is not possible yet.

The app has two flavors. `foss` is the default and the build distributed outside Google Play; `play` is the Google Play build. To build a debug APK of the default flavor:

```
./gradlew :app:assembleFossDebug
```

Modules: `:engine`, `:engine-sim`, `:weather`, `:caredb`, `:data`, `:app`.

## Contributing

See `CONTRIBUTING.md`. Outside contributions need a signed contributor licence agreement, `CLA.md`. The agreement is still a draft, so outside contributions cannot be merged yet.

## Translating

See `docs/TRANSLATING.md`. Translations are done on Hosted Weblate, in the Overgrown project.

## Licence

The app is GPL-3.0-only; see `LICENSE`. The care database in `overgrown-data` is AGPL-3.0-only.
