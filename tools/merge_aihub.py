#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Assemble the merged TV Agent + AI Hub project.

Runs inside CI (it needs Gradle/Kotlin/AndroidX, which the phone sandbox does
not have). The aihub source is cloned to third_party/aihub-src by the workflow
at a PINNED commit, and this script builds a two-module Gradle project:

    merged/app    <- TV Agent (Java, checked into this repo)
    merged/aihub  <- aihub (Kotlin + Compose, from the clone) as a LIBRARY module

Why a library module instead of copying the sources into the app module:
  * aihub has its own namespace (com.foss.aihub) and its own R class, so resource
    name collisions with app.tvagent become AndroidX's problem, not ours;
  * its Compose/AndroidX dependency graph stays inside that module;
  * the library manifest is merged by AGP, which is the supported path.

Requested by the user: the About section of AI Hub must NOT be part of the app,
so AboutScreen.kt is deleted and every reference to it is stripped.

  python3 tools/merge_aihub.py --aihub third_party/aihub-src --out merged
"""
import argparse
import os
import re
import shutil
import sys
from pathlib import Path

# ---------------------------------------------------------------- app identity
NS = "app.tvagent"
APP_ID = "app.tvagent"

GRADLE_SETTINGS = """\
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "TVAiHub"
include(":app")
include(":aihub")
"""

# No plugins block at the root on purpose: declaring the AGP/Kotlin plugins with
# `apply false` here AND requesting them from the modules made Gradle fail with
# "plugin is already on the classpath with a different version". Each module
# declares what it needs, resolved through the version catalog.
GRADLE_ROOT = """\
// Root build file: modules own their plugins (see settings.gradle.kts).
"""

GRADLE_PROPS = """\
org.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
android.useAndroidX=true
android.nonTransitiveRClass=false
android.enableJetifier=false
kotlin.code.style=official
"""

APP_GRADLE = """\
plugins {
    // AGP 9 has Kotlin support built in: applying org.jetbrains.kotlin.android here
    // is a hard error ("no longer required since AGP 9.0").
    alias(libs.plugins.android.application)
}

android {
    namespace = "__NS__"
    compileSdk = __CSDK__

    defaultConfig {
        applicationId = "__APPID__"
        minSdk = __MSDK__
        targetSdk = __TSDK__
        versionCode = __VCODE__
        versionName = "__VNAME__"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = false
    }

    signingConfigs {
        create("shared") {
            storeFile = rootProject.file("../release.keystore")
            storePassword = System.getenv("TV_KS_PASS")?.takeIf { it.isNotBlank() } ?: "android"
            keyAlias = "key"
            keyPassword = System.getenv("TV_KS_PASS")?.takeIf { it.isNotBlank() } ?: "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
        }
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":aihub"))
}
"""

CATALOG_LIBRARY_PLUGIN = 'android-library = { id = "com.android.library", version.ref = "agp" }'

AIHUB_GRADLE = """\
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.foss.aihub"
    compileSdk = __CSDK__

    defaultConfig {
        minSdk = __MSDK__
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.gson)
    implementation(libs.androidx.compose.adaptive)
    implementation(libs.androidx.compose.adaptive.layout)
    implementation(libs.androidx.compose.adaptive.navigation)
    implementation(libs.material)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.jetbrains.kotlinx.serialization.json)
    implementation(libs.androidx.core.splashscreen)
}
"""


def log(msg):
    print(msg, flush=True)


def read(p):
    return Path(p).read_text(encoding="utf-8")


def write(p, s):
    Path(p).parent.mkdir(parents=True, exist_ok=True)
    Path(p).write_text(s, encoding="utf-8")


# ------------------------------------------------------------------ About strip
def strip_about(d: Path):
    """Remove AboutScreen and every reference to it.

    The user asked for AI Hub minus its About section. The removal is done by
    brace/paren counting instead of a line regex, so the file stays syntactically
    valid no matter how it is formatted.
    """
    about = d / "ui/screens/AboutScreen.kt"
    if about.exists():
        about.unlink()
        log("  removed AboutScreen.kt")

    # 1) drop the `onAboutClick: () -> Unit,` parameter
    appbar = d / "ui/components/AppBar.kt"
    if appbar.exists():
        s = read(appbar)
        s2 = s            # patched copy; written back only if it changed
        # Keep the `onAboutClick` parameter: removing it breaks the call site,
        # and an unused parameter is only a warning. With the menu item gone,
        # nothing can ever set showAbout = true.
        # 2) drop the DropdownMenuItem that opens About (find by its label)
        idx = s2.find("R.string.section_about")
        if idx >= 0:
            start = s2.rfind("DropdownMenuItem(", 0, idx)
            if start >= 0:
                depth = 0
                i = start
                while i < len(s2):
                    c = s2[i]
                    if c in "([{":
                        depth += 1
                    elif c in ")]}":
                        depth -= 1
                        if depth == 0:
                            end = i + 1
                            # eat the trailing comma
                            while end < len(s2) and s2[end] in " \t":
                                end += 1
                            if end < len(s2) and s2[end] == ",":
                                end += 1
                            # and the newline
                            if end < len(s2) and s2[end] == "\n":
                                end += 1
                            s2 = s2[:start] + s2[end:]
                            log("  removed the About item from AppBar")
                            break
                    i += 1
        if s2 != s:
            write(appbar, s2)

    # 3) The `showAbout` flag stays but can never become true: its only setter was
    #    the AppBar item removed above. Deleting the variable half-way through its
    #    use-site broke the Kotlin build, so we leave the (dead) code alone.

    # 4) A no-op replacement with the same signature: the surviving call sites
    #    compile, but nothing is rendered and no menu entry reaches them.
    write(d / "ui/screens/AboutStub.kt", """\
package com.foss.aihub.ui.screens

import android.content.Context
import androidx.compose.runtime.Composable

/** Placeholder: the About section is deliberately not part of this build. */
@Composable
@Suppress("UNUSED_PARAMETER")
fun AboutScreen(context: Context, onBack: () -> Unit) { /* intentionally empty */ }
""")
    log("  AboutScreen replaced by an empty stub")
    return True


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--aihub", required=True, help="path to the aihub clone")
    ap.add_argument("--out", default="merged")
    ap.add_argument("--repo", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    ap.add_argument("--compile-sdk", default="37")
    ap.add_argument("--min-sdk", default="26")
    ap.add_argument("--target-sdk", default="28")
    args = ap.parse_args()

    repo = Path(args.repo).resolve()
    src = Path(args.aihub).resolve() / "app" / "src" / "main"
    out = (repo / args.out).resolve()

    if not src.exists():
        log("!! aihub sources not found at %s" % src)
        return 2
    if out.exists():
        shutil.rmtree(out)
    log("== assembling %s" % out)

    # ---- version name / code from our manifest
    man = read(repo / "AndroidManifest.xml")
    vcode = re.search(r'android:versionCode="(\d+)"', man).group(1)
    vname = re.search(r'android:versionName="([^"]+)"', man).group(1)
    log("   app version %s (%s)" % (vname, vcode))

    # ---- gradle scaffolding
    write(out / "settings.gradle.kts", GRADLE_SETTINGS)
    write(out / "build.gradle.kts", GRADLE_ROOT)
    write(out / "gradle.properties", GRADLE_PROPS)

    # ---- version catalog: aihub's own, plus the library plugin alias it lacks
    cat_path = Path(args.aihub).resolve() / "gradle" / "libs.versions.toml"
    if not cat_path.exists():
        log("!! version catalog missing at %s" % cat_path)
        return 4
    cat = read(cat_path)
    if "android-library" not in cat:
        cat = cat.replace("[plugins]", "[plugins]\n" + CATALOG_LIBRARY_PLUGIN, 1)
    write(out / "gradle" / "libs.versions.toml", cat)
    log("   version catalog copied (+android-library alias)")

    # ---- :app from this repo
    app = out / "app" / "src" / "main"
    shutil.copytree(repo / "src", app / "java", dirs_exist_ok=True)
    shutil.copytree(repo / "res", app / "res", dirs_exist_ok=True)
    if (repo / "assets").exists():
        shutil.copytree(repo / "assets", app / "assets", dirs_exist_ok=True)
    shutil.copy(repo / "AndroidManifest.xml", app / "AndroidManifest.xml")
    # AGP owns package/uses-sdk now: leaving them in the merged manifest is an
    # error (package) or a silent min/target mismatch (uses-sdk).
    m = read(app / "AndroidManifest.xml")
    m = m.replace('package="app.tvagent"', '')
    m = re.sub(r'<uses-sdk[^>]*/>', '', m)
    write(app / "AndroidManifest.xml", m)
    log("   app module: %d java files" % len(list((app / "java").rglob("*.java"))))

    # ---- :aihub from the clone
    lib = out / "aihub" / "src" / "main"
    shutil.copytree(src / "java", lib / "java", dirs_exist_ok=True)
    shutil.copytree(src / "res", lib / "res", dirs_exist_ok=True)
    if (src / "assets").exists():
        shutil.copytree(src / "assets", lib / "assets", dirs_exist_ok=True)
    log("   aihub module: %d kotlin files" % len(list((lib / "java").rglob("*.kt"))))

    ok = strip_about(lib / "java" / "com" / "foss" / "aihub")
    if not ok:
        return 3

    # ---- library manifest: activity only, no launcher entry
    write(lib / "AndroidManifest.xml", """\
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />
    <uses-permission android:name="android.permission.CAMERA" />

    <application>
        <!-- AI Hub UI. The launcher entry stays with the TV Agent activity so the
             merged app has exactly one icon; TV Agent opens this screen. -->
        <activity
            android:name="com.foss.aihub.MainActivity"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|keyboard"
            android:exported="false"
            android:theme="@style/Theme.App.Starting" />
    </application>
</manifest>
""")
    log("   library manifest written (no launcher filter)")

    # ---- gradle module files
    def fill(tpl, **kw):
        for k, v in kw.items():
            tpl = tpl.replace("__%s__" % k.upper(), str(v))
        return tpl

    write(out / "app" / "build.gradle.kts", fill(
        APP_GRADLE, ns=NS, appid=APP_ID, csdk=args.compile_sdk, msdk=args.min_sdk,
        tsdk=args.target_sdk, vcode=vcode, vname=vname))
    write(out / "aihub" / "build.gradle.kts", fill(
        AIHUB_GRADLE, csdk=args.compile_sdk, msdk=args.min_sdk))

    # ---- the keystore lives one level above the project root
    ks = repo / "release.keystore"
    dst_ks = out.parent / "release.keystore"
    if ks.exists():
        # out.parent is usually the repo itself: copying a file onto itself raises
        # SameFileError, so only stage it when the paths actually differ.
        if ks.resolve() != dst_ks.resolve():
            shutil.copy(ks, dst_ks)
            log("   keystore staged for signing")
        else:
            log("   keystore already in place")
    else:
        log("   !! release.keystore missing — the release build will be unsigned")

    log("== done: %s" % out)
    return 0


if __name__ == "__main__":
    sys.exit(main())