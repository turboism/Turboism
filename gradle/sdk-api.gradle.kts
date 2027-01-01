import dev.turboism.gradle.internal.VerificationStamps
import org.gradle.api.tasks.Exec
import org.gradle.jvm.tasks.Jar

val sdkApiBaselineTool = layout.projectDirectory.file("scripts/sdk-api/sdk_api_baseline_cli.py")
val sdkApiHelperFiles =
    fileTree("scripts/sdk-api") {
        include("sdk_api_baseline*.py")
    }

val checkSdkApiBaselineTool by
    tasks.registering(Exec::class) {
        group = "verification"
        description = "Runs deterministic SDK API baseline mutation and compatibility selftests."
        workingDir(rootDir)
        inputs.files(
            sdkApiHelperFiles,
            "scripts/test/test_sdk_api_baseline.sh",
            "scripts/test/sdk_api_baseline_selftest.py",
            "scripts/test/sdk_api_baseline_selftest_fixtures.py",
        )
        VerificationStamps.apply(this)
        commandLine("bash", "scripts/test/test_sdk_api_baseline.sh")
    }

val generateSdkApiReport by
    tasks.registering(Exec::class) {
        group = "verification"
        description =
            "Generates the current pre-release public SDK surface for review without changing a baseline."
        dependsOn(":sdk:jar")
        val sdkJarArtifact = project(":sdk").tasks.named<Jar>("jar").flatMap { it.archiveFile }
        val toolPath = sdkApiBaselineTool.asFile.absolutePath
        val output = layout.buildDirectory.file("reports/sdk-api/current.txt")
        inputs.file(sdkJarArtifact).withPathSensitivity(org.gradle.api.tasks.PathSensitivity.NONE)
        inputs.files(sdkApiHelperFiles)
        outputs.file(output)
        outputs.cacheIf { true }
        doFirst {
            commandLine(
                "python3",
                toolPath,
                "dump",
                "--input",
                sdkJarArtifact.get().asFile.absolutePath,
                "--package-prefix",
                "dev.turboism.sdk",
                "--output",
                output.get().asFile.absolutePath,
            )
        }
    }

val sdkApiCurrent = layout.projectDirectory.file("sdk/api-contracts/current.txt")
val sdkApiCurrentReport = layout.buildDirectory.file("reports/sdk-api/current.txt")
val sdkNoPluginConsumerList =
    layout.projectDirectory.file("sdk/api-contracts/no-plugin-consumer.txt")

val checkSdkApiCurrent by
    tasks.registering(Exec::class) {
        group = "verification"
        description =
            "Verifies the public SDK surface matches the reviewed current snapshot and keeps the plugin-consumer guard."
        dependsOn(generateSdkApiReport)
        inputs.files(sdkApiCurrent, sdkApiCurrentReport, sdkApiHelperFiles, sdkNoPluginConsumerList)
        inputs.files(
            fileTree("plugins") {
                include("*/src/main/java/**/*.java")
                include("shared/*/src/main/java/**/*.java")
            }
        )
        workingDir(rootDir)
        commandLine(
            "python3",
            sdkApiBaselineTool.asFile.absolutePath,
            "verify-current",
            "--input",
            sdkApiCurrentReport.get().asFile.absolutePath,
            "--current",
            sdkApiCurrent.asFile.absolutePath,
            "--plugins",
            rootDir.resolve("plugins").absolutePath,
            "--no-consumer-list",
            sdkNoPluginConsumerList.asFile.absolutePath,
        )
        VerificationStamps.apply(this)
    }

tasks.register("updateSdkApiCurrent") {
    group = "build setup"
    description = "Refreshes the public SDK snapshot for explicit diff review."
    dependsOn(generateSdkApiReport)
    val reportFile = sdkApiCurrentReport
    val currentFile = sdkApiCurrent.asFile
    doLast {
        reportFile.get().asFile.copyTo(currentFile, overwrite = true)
    }
}

val sdkApiCompatTool = layout.projectDirectory.file("scripts/sdk-api/sdk_api_compat_cli.py")
val sdkApiCompatFiles =
    fileTree("scripts/sdk-api") {
        include("sdk_api_compat*.py")
    }
val sdkApiRetirementsManifest = layout.projectDirectory.file("sdk/api-contracts/retirements.json")
val sdkApiCompatPolicy = layout.projectDirectory.file("sdk/api-contracts/compat-policy.json")
val cubismReviewedReleases =
    layout.projectDirectory.file("compatibility/cubism/reviewed-releases.json")
val pythonSdkApiCurrent = layout.projectDirectory.file("sdk/api-contracts/python-current.json")
val pythonBridgeWireContract =
    layout.projectDirectory.file("sdk/api-contracts/python-bridge-wire-contract.json")
val generatedPythonSdkDir = layout.buildDirectory.dir("python-sdk-dist/src/turboism")

val checkSdkApiCompatibilitySelfTest by
    tasks.registering(Exec::class) {
        group = "verification"
        description =
            "Runs unit and integration tests for Java and Python SDK API compatibility checks."
        workingDir(rootDir)
        inputs.files(
            sdkApiHelperFiles,
            sdkApiCompatFiles,
            "scripts/sdk_api_since.py",
            "scripts/turboism_dev/versions.py",
            "scripts/test/test_sdk_api_compatibility.py",
            fileTree("scripts/test/sdk_api_compatibility_tests") { include("*.py") },
            sdkApiRetirementsManifest,
            sdkApiCompatPolicy,
            cubismReviewedReleases,
            pythonSdkApiCurrent,
            pythonBridgeWireContract,
            fileTree("scripts/python_sdk_template") { include("_runtime*.py") },
            "runtime/src/main/java/dev/turboism/script/host/PythonHostManager.java",
            "runtime/src/main/java/dev/turboism/script/gateway/PythonSdkGatewaySession.java",
        )
        commandLine("python3", "-m", "unittest", "scripts.test.test_sdk_api_compatibility")
        environment("JAVA_HOME", System.getProperty("java.home"))
        VerificationStamps.apply(this)
    }

val checkSdkApiCompatibility by
    tasks.registering(Exec::class) {
        group = "verification"
        description =
            "Blocks breaking changes to the public Java and Python SDK API surface against release and base-branch baselines."
        dependsOn(
            checkSdkApiCompatibilitySelfTest,
            generateSdkApiReport,
            ":runtime:generatePythonSdkBindings",
        )
        workingDir(rootDir)
        val baseRef = providers.environmentVariable("TURBOISM_SDK_API_BASE_REF").orElse("")
        inputs.property("baseRef", baseRef)
        inputs.files(
            sdkApiCompatFiles,
            "scripts/sdk_api_since.py",
            "scripts/turboism_dev/versions.py",
            sdkApiCurrentReport,
            sdkApiCurrent,
            sdkApiRetirementsManifest,
            sdkApiCompatPolicy,
            cubismReviewedReleases,
            pythonSdkApiCurrent,
            pythonBridgeWireContract,
            fileTree("scripts/python_sdk_template") { include("_runtime*.py") },
            "scripts/python_sdk_template/plugin_cli.py",
            fileTree("scripts/python_sdk_template") { include("_plugin_cli_*.py") },
            "runtime/src/main/java/dev/turboism/script/host/PythonHostManager.java",
            "runtime/src/main/java/dev/turboism/script/gateway/PythonSdkGatewaySession.java",
        )
        inputs.dir(generatedPythonSdkDir)
        val compatToolPath = sdkApiCompatTool.asFile.absolutePath
        val javaCurrentPath = sdkApiCurrentReport.map { it.asFile.absolutePath }
        val javaSnapshotPath = sdkApiCurrent.asFile.absolutePath
        val retirementsManifestPath = sdkApiRetirementsManifest.asFile.absolutePath
        val compatPolicyPath = sdkApiCompatPolicy.asFile.absolutePath
        val reviewedReleasesPath = cubismReviewedReleases.asFile.absolutePath
        val pythonSdkPath = generatedPythonSdkDir.map { it.asFile.absolutePath }
        val pythonSnapshotPath = pythonSdkApiCurrent.asFile.absolutePath
        val bridgeContractPath = pythonBridgeWireContract.asFile.absolutePath
        val repoRootPath = rootDir.absolutePath
        doFirst {
            val args =
                mutableListOf(
                    "python3",
                    compatToolPath,
                    "check",
                    "--java-current",
                    javaCurrentPath.get(),
                    "--java-snapshot",
                    javaSnapshotPath,
                    "--retirements-manifest",
                    retirementsManifestPath,
                    "--compat-policy",
                    compatPolicyPath,
                    "--reviewed-releases",
                    reviewedReleasesPath,
                    "--python-sdk-dir",
                    pythonSdkPath.get(),
                    "--python-snapshot",
                    pythonSnapshotPath,
                    "--bridge-contract",
                    bridgeContractPath,
                    "--repo-root",
                    repoRootPath,
                )
            val resolvedBaseRef = baseRef.get().trim()
            if (resolvedBaseRef.isNotEmpty()) {
                args += listOf("--base-ref", resolvedBaseRef)
            }
            commandLine(args)
        }
        VerificationStamps.apply(this)
    }

val checkPythonSdkApiCurrent by
    tasks.registering(Exec::class) {
        group = "verification"
        description =
            "Verifies the generated Python SDK API surface matches sdk/api-contracts/python-current.json."
        dependsOn(":runtime:generatePythonSdkBindings")
        workingDir(rootDir)
        inputs.files(
            sdkApiCompatFiles,
            pythonSdkApiCurrent,
            fileTree("scripts/python_sdk_template") { include("_runtime*.py") },
            "scripts/python_sdk_template/plugin_cli.py",
            fileTree("scripts/python_sdk_template") { include("_plugin_cli_*.py") },
        )
        inputs.dir(generatedPythonSdkDir)
        val compatToolPath = sdkApiCompatTool.asFile.absolutePath
        val pythonSdkPath = generatedPythonSdkDir.map { it.asFile.absolutePath }
        val pythonSnapshotPath = pythonSdkApiCurrent.asFile.absolutePath
        doFirst {
            commandLine(
                "python3",
                compatToolPath,
                "verify-python-current",
                "--python-sdk-dir",
                pythonSdkPath.get(),
                "--current",
                pythonSnapshotPath,
            )
        }
        VerificationStamps.apply(this)
    }

tasks.register<Exec>("updatePythonSdkApiCurrent") {
    group = "build setup"
    description =
        "Refreshes sdk/api-contracts/python-current.json from the generated Python SDK for explicit diff review."
    dependsOn(":runtime:generatePythonSdkBindings")
    workingDir(rootDir)
    val compatToolPath = sdkApiCompatTool.asFile.absolutePath
    val pythonSdkPath = generatedPythonSdkDir.map { it.asFile.absolutePath }
    val pythonSnapshotPath = pythonSdkApiCurrent.asFile.absolutePath
    doFirst {
        commandLine(
            "python3",
            compatToolPath,
            "dump-python",
            "--python-sdk-dir",
            pythonSdkPath.get(),
            "--output",
            pythonSnapshotPath,
        )
    }
}
