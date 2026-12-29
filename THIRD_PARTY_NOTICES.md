# Third-party components

The [MIT license](LICENSE) covers GAIA Code's own source. Dependencies retain
their respective licenses and attribution requirements.

The [Gradle wrapper](gradle/wrapper/gradle-wrapper.properties) is distributed
under the [Apache License 2.0](gradle/wrapper/LICENSE). See the accompanying
[Gradle notice](gradle/wrapper/NOTICE).

The [version catalog](gradle/libs.versions.toml) and each module's Gradle build
file identify dependencies including AndroidX, Kotlin, OkHttp, CommonMark and jsoup.
The Kotlin SDK comes from the [GAIA Android repository](https://github.com/gaia-framework/gaia-android)
at the [pinned commit](gradle/code-sdk-revision.txt).

Before [distribution](docs/release.md), review the output of
`bash gradlew :app:dependencies --configuration releaseRuntimeClasspath`
and preserve the relevant copyright, license and notice files in distributed artifacts.
