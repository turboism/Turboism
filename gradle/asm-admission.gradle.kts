import dev.turboism.gradle.internal.VerificationStamps
import dev.turboism.gradle.internal.asm.AsmAdmissionSnapshots
import dev.turboism.gradle.internal.asm.CheckAsmDependencyModelTask
import dev.turboism.gradle.internal.asm.CheckAsmSupplyChainAdmissionTask
import dev.turboism.gradle.internal.asm.CheckResolvedBytecodeDependencyGraphTask
import org.gradle.api.Project
import org.gradle.api.attributes.Usage

// The admission model is a function of every build script the gate would read; the
// exclusion set mirrors asm_admission_gate.py's own ignored directories.
private fun Project.admissionBuildScripts() =
    fileTree(rootDir) {
        include("**/*.gradle", "**/*.gradle.kts", "**/libs.versions.toml")
        exclude(
            ".git/**",
            "**/.gradle/**",
            "**/build/**",
            "**/dist/**",
            "**/release/**",
            ".worktrees/**",
        )
    }

private fun Project.hasProductionMainSources(): Boolean {
    val mainDir = file("src/main")
    return mainDir.isDirectory && mainDir.walkTopDown().any { it.isFile }
}

val asmAdmissionProductionClasses by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(
            Usage.USAGE_ATTRIBUTE,
            objects.named(Usage::class.java, "turboism-production-classes"),
        )
    }
}

val expectedProductionModulePaths =
    subprojects.filter { it.hasProductionMainSources() }.map { it.path }.toSortedSet()
val collectedProductionModulePaths = linkedSetOf<String>()

subprojects.forEach { candidate ->
    candidate.pluginManager.withPlugin("turboism.java-conventions") {
        if (candidate.hasProductionMainSources()) {
            collectedProductionModulePaths += candidate.path
            dependencies.add(
                asmAdmissionProductionClasses.name,
                dependencies.project(
                    mapOf(
                        "path" to candidate.path,
                        "configuration" to "productionClassesElements",
                    )
                ),
            )
        }
    }
}

tasks.register<CheckResolvedBytecodeDependencyGraphTask>("checkResolvedBytecodeDependencyGraph") {
    group = "verification"
    description =
        "Resolve production graphs and reject unadmitted ASM or any " +
            "${AsmAdmissionSnapshots.FORBIDDEN_AGENT_NAME} component."
    buildScripts.from(admissionBuildScripts(), file("gradle/asm-admission.gradle.kts"))
    expectedProductionProjects.set(expectedProductionModulePaths)
    resolvedConfigurations.set(provider { AsmAdmissionSnapshots.collectResolvedGraph(rootProject) })
    stampFile.set(VerificationStamps.stampFile(this))
}

tasks.register<CheckAsmDependencyModelTask>("checkAsmDependencyModel") {
    group = "verification"
    description =
        "Verify Gradle's configured model admits only runtime implementation ASM 9.7.1 and Maven Central."
    buildScripts.from(admissionBuildScripts(), file("gradle/asm-admission.gradle.kts"))
    declaredDependencies.set(
        provider { AsmAdmissionSnapshots.collectDeclaredDependencies(rootProject) }
    )
    repositories.set(provider { AsmAdmissionSnapshots.collectRepositories(rootProject) })
    stampFile.set(VerificationStamps.stampFile(this))
}

tasks.register<CheckAsmSupplyChainAdmissionTask>("checkAsmSupplyChainAdmission") {
    group = "verification"
    description = "Verify the exact ASM 9.7.1 dependency, API boundary, and supply-chain evidence."
    dependsOn("checkAsmDependencyModel", "checkResolvedBytecodeDependencyGraph")
    workingDirectory.set(layout.projectDirectory)
    admissionInputs.from(
        "scripts/test/test_asm_supply_chain_admission.sh",
        "scripts/test/asm_admission_gate.py",
        "scripts/dev/worktree-id.sh",
        "validation/supply-chain/asm-9.7.1-supply-chain-admission.tsv",
        admissionBuildScripts(),
    )
    productionClassesDirs.from(asmAdmissionProductionClasses)
    expectedProductionModules.set(expectedProductionModulePaths)
    collectedProductionModules.set(provider { collectedProductionModulePaths.toSet() })
    stampFile.set(VerificationStamps.stampFile(this))
}
