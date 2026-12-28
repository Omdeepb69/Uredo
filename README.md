<p align="center"><img src="docs/hero.png" alt="Three screens of Uredo: the course drawn as a leaf, a lesson with a program that has just run, and the profiler pointing at the slowest line"></p>

# Uredo

An Android app that teaches Rust, from the first line to writing an async runtime. The real Rust compiler is inside it, so everything works without a connection: lessons, exercises, projects, cargo, tests and all.

There are no accounts, no streaks and no ads. Nothing you write leaves the phone.

**[Download the APK](https://github.com/Omdeepb69/Uredo/releases/latest)** for Android 10 or later on a 64-bit ARM device, which is nearly every phone sold in recent years. Open the file on the phone and allow installing from that source. On first start the app unpacks its compiler once. Allow about 500 MB of storage in total.

## The path

<img align="right" width="270" src="docs/welcome.png" alt="The first screen: orange spores on a dark leaf, and three places to start from">

Rust the language is named after rust, the fungus. *Uredo* is the stage in its life that repeats and takes hold, so the course is a leaf, and what you learn spreads across it.

There are 12 chapters with 67 lessons: first words, ownership, borrowing, shapes, failure, collections, traits, iterators, pointers, concurrency, craft, and what lies beneath. You run code from the first screen, predict what a program prints, judge whether the compiler will accept it, and write your own against real tests.

Ten projects in 30 stages follow: a word counter, a to-do list, a search tool, a JSON reader, a database that survives a crash, a thread pool, a web server, an async runtime, a small language and an arena allocator.

Every lesson is open from the start. The path is only a suggestion.

<br clear="right">

## The lens

The lens runs your program and records its memory after each step: what is on the stack, what is on the heap, who owns it and who has borrowed it. Drag through time and watch a value move, or a list outgrow its block.

It works on lessons and on anything you type yourself. Colours mean the same thing everywhere in the app: orange owns, teal is a shared borrow, pink is an exclusive one.

<br clear="right">

## The bench

<p>
<img width="32%" src="docs/run.png" alt="A program that has just been built and run on the phone">
<img width="32%" src="docs/profile.png" alt="The profiler, showing the hottest lines of a program">
</p>

A workspace with real cargo projects: an editor that checks while you type, a terminal, tests, clippy, rustfmt, macro expansion, documentation and a profiler that points at the slow line. These crates work offline: anyhow, clap, itertools, rand, rayon, regex, serde, serde_json, thiserror and tokio.

## Recall and the atlas

<p>
<img width="32%" src="docs/atlas.png" alt="The atlas, open at a page on choosing between text types">
<img width="32%" src="docs/lesson.png" alt="A lesson with a small program and its output">
</p>

**Recall** shows what holds and what is slipping. A word gets wider as the idea takes hold and thins as you forget it, and practice brings back whatever is about to go. The **atlas** is for looking things up: 40 pages with examples that run, and 46 compiler errors explained.

On a tablet, the leaf opens to both sides and the bench puts the code next to the panel.

## How it works

```
app/        The Android app. Kotlin and Compose foundation, no UI library.
course/     The course as plain text, and compile.py, which turns it into assets.
lens/       Rust. Rewrites a program so that it reports its own memory; also names profiler samples.
toolchain/  Fetches and lays out Rust for Android, vendors the crates, joins everything into an APK.
```

**Running a compiler on Android.** Android 10 and later refuse to execute files an app has written, but they do execute files installed with it. So each program of the toolchain is shipped as `lib/arm64-v8a/lib….so`, and `files/rust/` holds links with the names the tools expect. Programs the learner compiles are started through `/system/bin/linker64`, which is allowed to load them. `toolchain/shim` does the same for whatever cargo starts.

**The course is checked by the compiler.** `course/compile.py` compiles and runs all of it. Each prediction is what the program really prints, each rejected program fails with the error the text names, each starting point fails its checks and each solution passes them. If one claim is wrong, the build stops.

**The network permission.** The app itself never connects to anything. Android asks for `INTERNET` before a program may open any socket, even to 127.0.0.1, and the web server project does that.

## Build it yourself

You need Linux with the Rust version in `toolchain/RUST_VERSION`, Java 21, Python 3.11 or later, and the Android SDK with platform 36, build-tools and an NDK.

```
rustup target add aarch64-linux-android
./build.sh aarch64          # dist/uredo-arm64.apk
```

The first run makes a signing key, `toolchain/uredo.jks`, and its password, `toolchain/uredo.pass`. Git ignores both. Keep them safe, because Android only accepts an update signed with the same key.

For the emulator, use `rustup target add x86_64-linux-android` and `./build.sh x86_64 --debug`. A debug build can also prove itself on a device, by solving every exercise and project with the compiler it carries:

```
adb shell am start -n dev.uredo/.DebugActivity -e prove 0/1
adb shell run-as dev.uredo cat files/prove0.txt
```

## Release a new version

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, and commit.
2. Push a tag with the same version:

```
git tag v1.1
git push origin v1.1
```

[The release workflow](.github/workflows/release.yml) builds the app from nothing, checks the course, signs the APK and publishes it. To look at a release before anyone else does, use *Run workflow* on the Actions page instead of a tag. That leaves a draft.

The compiler comes from [Termux](https://termux.dev), which only serves its newest Rust. After Termux moves on, the workflow stops and says which version to put in `toolchain/RUST_VERSION`. The next run then checks the whole course against it.

In a fork, add your own key as the repository secrets `UREDO_KEY` (the keystore, in base64) and `UREDO_KEY_PASSWORD`.

## What it is made of

The compiler is the work of the Rust project, built for Android by Termux. The typefaces are [Recursive](https://www.recursive.design) and [Anybody](https://github.com/Etcetera-Type-Co/Anybody), both under the SIL Open Font Licence. Everything the app contains, with its licences, is listed in [notices.txt](app/src/main/assets/notices.txt) and in the app under Recall, *What this app is made of*.
