// A study, not part of FluxTV's build: compiles app/'s own sources for a desktop JVM (port-study/README.md).
pluginManagement { repositories { mavenCentral(); gradlePluginPortal(); google() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "fluxtv-desktop-spike"
include(":ui-desktop")
