plugins {
    id("org.jetbrains.kotlin.jvm")
    `java-library`
}

kotlin { jvmToolchain(17) }

// Tests open these by path. Undeclared, Gradle would keep reusing an old result after one of them changes.
tasks.test {
    inputs.dir("../app/src/main/assets/foods").withPropertyName("shippedFoods").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("../app/src/main/assets/catalog.json").withPropertyName("exerciseCatalog").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("../foods/coverage").withPropertyName("foodCoverage").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file("../../contracts/sync/v1/examples/workout.json").withPropertyName("syncContract").withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(layout.buildDirectory.file("food-coverage.tsv")).withPropertyName("foodCoverageReport")
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    // Android provides org.json in the framework. Compiling against it without exporting or packaging it keeps
    // the app on the device's implementation; JVM tests supply the reference implementation explicitly.
    compileOnly("org.json:json:20240303")
    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
