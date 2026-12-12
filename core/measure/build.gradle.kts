plugins { alias(libs.plugins.kotlin.jvm) }

kotlin {
    jvmToolchain(17)
    explicitApi()
}

dependencies {
    api(project(":core:geometry"))
    api(project(":core:dxf"))
    api(libs.coroutines.core)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test { useJUnitPlatform() }

// reuse the synthetic DXF fixtures from :core:dxf
sourceSets["test"].resources.srcDir("../dxf/src/test/resources")
