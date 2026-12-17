plugins {
    id("kaigiscript.coverage.report")
}

dependencies {
    kover(projects.core.pipeline)
    kover(projects.data.models)
    kover(projects.app)
}

tasks.register("check") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Runs build-logic tests; module checks run through their own check tasks."
    dependsOn(gradle.includedBuild("build-logic").task(":test"))
}
