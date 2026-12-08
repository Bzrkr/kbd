plugins { id("org.jetbrains.kotlin.jvm") }
dependencies {
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
dependencies { implementation(project(":dictionary")) }
