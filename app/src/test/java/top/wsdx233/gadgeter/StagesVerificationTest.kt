package top.wsdx233.gadgeter

import net.dongliu.apk.parser.parser.BinaryXmlParser
import net.dongliu.apk.parser.parser.XmlTranslator
import net.dongliu.apk.parser.struct.resource.ResourceTable
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.wsdx233.gadgeter.patcher.ApkSignerUtil
import top.wsdx233.gadgeter.patcher.AxmlPatcher
import top.wsdx233.gadgeter.patcher.ConfigValidator
import top.wsdx233.gadgeter.patcher.GadgetInjector
import top.wsdx233.gadgeter.patcher.NetworkSecurityPatcher
import top.wsdx233.gadgeter.patcher.PackageCloner
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StagesVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // --- Stage 1: Split APK cleanup + Manifest flags ---
    @Test
    fun stage1_cleanSplitRequirements_roundTripsBinaryXml() {
        val manifestFile = tempFolder.newFile("AndroidManifest_split.xml")
        manifestFile.writeBytes(buildSampleManifestAxml(includeSplitFlags = true))

        val res = AxmlPatcher.cleanSplitRequirements(manifestFile)
        assertTrue("Expected split cleanup to modify manifest, err=${res.error}", res.modified)

        val xml = translateAxml(manifestFile.readBytes())
        assertTrue("Expected isSplitRequired=false in:\n$xml", xml.contains("isSplitRequired=\"false\""))
        assertTrue("Expected requiredSplitTypes=\"\" in:\n$xml", xml.contains("requiredSplitTypes=\"\""))
        assertTrue("Expected splitTypes=\"\" in:\n$xml", xml.contains("splitTypes=\"\""))
        assertTrue("Expected splits.required value=\"false\" in:\n$xml", xml.contains("value=\"false\""))
    }

    // --- Stage 2: Application flags + Smali preferred hook method ---
    @Test
    fun stage2_applicationFlagsAndPreferredHooks() {
        val manifestFile = tempFolder.newFile("AndroidManifest_flags.xml")
        manifestFile.writeBytes(buildSampleManifestAxml(includeSplitFlags = false))

        val patchRes = AxmlPatcher.patchApplicationFlags(
            manifestFile = manifestFile,
            forceExtractNativeLibs = true,
            enableDebuggable = true
        )
        assertTrue("Expected manifest flags patch to succeed, err=${patchRes.error}", patchRes.modified)

        val xml = translateAxml(manifestFile.readBytes())
        assertTrue("Expected extractNativeLibs=true in:\n$xml", xml.contains("extractNativeLibs=\"true\""))
        assertTrue("Expected debuggable=true in:\n$xml", xml.contains("debuggable=\"true\""))

        // Verify Smali preferred hook method = onCreate works accurately
        val smaliFile = tempFolder.newFile("MainActivity.smali")
        smaliFile.writeText(
            """
            .class public Lcom/demo/app/MainActivity;
            .super Landroid/app/Activity;

            .method public constructor <init>()V
                .locals 0
                invoke-direct {p0}, Landroid/app/Activity;-><init>()V
                return-void
            .end method

            .method protected onCreate(Landroid/os/Bundle;)V
                .locals 0
                invoke-super {p0, p1}, Landroid/app/Activity;->onCreate(Landroid/os/Bundle;)V
                return-void
            .end method
            """.trimIndent()
        )
        val hookRes = GadgetInjector.injectLoadLibraryWithFallback(
            smaliFile = smaliFile,
            libName = "frida-gadget",
            preferredMethod = "onCreate"
        )
        assertTrue("Expected onCreate hook success, reason=${hookRes.reason}", hookRes.success)
        assertEquals("onCreate(Landroid/os/Bundle;)V", hookRes.hookMethod)
        val patchedSmali = smaliFile.readText()
        assertTrue(patchedSmali.contains("const-string v0, \"frida-gadget\""))
        assertTrue(patchedSmali.contains("invoke-static {v0}, Ljava/lang/System;->loadLibrary(Ljava/lang/String;)V"))
    }

    // --- Stage 3: ConfigValidator + Script Bundling ---
    @Test
    fun stage3_configValidatorAndScriptBundling() {
        val lib = ConfigValidator.normalizeLibraryName("custom")
        assertEquals("custom.so", lib.fileName)
        assertEquals("custom", lib.loadLibraryName)
        assertEquals("custom.config.so", lib.configFileName)
        assertEquals("custom.script.so", lib.scriptFileName)

        assertFalse(ConfigValidator.validateJsonConfig("{invalid").isValid)

        val orgJsonAvailable = try {
            org.json.JSONObject("{}").length() == 0
        } catch (_: RuntimeException) {
            false
        }
        if (orgJsonAvailable) {
            val bundled = ConfigValidator.prepareScriptConfig(
                normalizedJson = """{"interaction":{"type":"script","path":""}}""",
                scriptFileName = "libfrida-gadget.script.so",
                hasBundledScript = true
            )
            assertTrue(bundled.second)
            assertTrue(bundled.first.contains("libfrida-gadget.script.so"))

            val devicePath = ConfigValidator.prepareScriptConfig(
                normalizedJson = """{"interaction":{"type":"script","path":"/data/local/tmp/test.js"}}""",
                scriptFileName = "libfrida-gadget.script.so",
                hasBundledScript = true
            )
            assertFalse(devicePath.second)
            assertTrue(devicePath.first.contains("/data/local/tmp/test.js"))

            assertEquals(
                "listen :27042",
                ConfigValidator.extractInteractionSummary("""{"interaction":{"type":"listen","port":27042}}""")
            )
            assertEquals(
                "script (bundled)",
                ConfigValidator.extractInteractionSummary("""{"interaction":{"type":"script","path":"libfrida-gadget.script.so"}}""")
            )
        }
    }

    // --- Stage 4: CacheCleaner preserves Vault, attached JS script & local .so ---
    @Test
    fun stage4_cacheCleanerPreservesDurableAssets() {
        val fakeCache = tempFolder.newFolder("cache")
        val vaultDir = File(fakeCache, "gadgets").apply { mkdirs() }
        val vaultSo = File(vaultDir, "libfrida-gadget-16.5.6-arm64.so").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val scriptFile = File(fakeCache, "gadget_script.js").apply { writeText("console.log('hi');") }
        val customSo = File(fakeCache, "custom_gadget.so").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val tempWorkDir = File(fakeCache, "patch_work_123").apply { mkdirs() }
        File(tempWorkDir, "temp.dex").writeBytes(byteArrayOf(7, 8, 9))
        val tempApk = File(fakeCache, "picked.apk").apply { writeBytes(byteArrayOf(10, 11)) }

        val removed = top.wsdx233.gadgeter.util.CacheCleaner.clearTransientCacheDir(fakeCache)
        assertEquals(2, removed)
        assertTrue(vaultSo.exists())
        assertTrue(scriptFile.exists())
        assertTrue(customSo.exists())
        assertFalse(tempWorkDir.exists())
        assertFalse(tempApk.exists())
    }

    // --- Stage 5: Keystore alias listing + APK sign & verify ---
    @Test
    fun stage5_keystoreAliasListingAndApkSignVerify() {
        val ksFile = tempFolder.newFile("test_key.p12")
        val pass = "secret123"
        val alias = "myalias"
        createTestPkcs12(ksFile, pass, alias)

        val aliasesRes = ApkSignerUtil.listKeystoreAliases(ksFile, pass)
        assertTrue("Expected alias read success: ${aliasesRes.exceptionOrNull()?.message}", aliasesRes.isSuccess)
        val (_, aliases) = aliasesRes.getOrThrow()
        assertEquals(listOf(alias), aliases)

        val rawApk = tempFolder.newFile("unsigned.apk")
        val signedApk = tempFolder.newFile("signed.apk")
        ZipOutputStream(FileOutputStream(rawApk)).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write(buildSampleManifestAxml(includeSplitFlags = false))
            zip.closeEntry()
        }
        ApkSignerUtil.signApk(rawApk, signedApk)
        val verify = ApkSignerUtil.verifyApk(signedApk)
        assertTrue("Expected APK verification pass: ${verify.errors}", verify.isVerified)
        assertTrue(verify.schemes.contains("v2"))
    }

    // --- Stage 6: Network Security Config AXML & resources.arsc injection ---
    @Test
    fun stage6_networkSecurityConfigAxmlAndArscInjection() {
        val nscAxml = NetworkSecurityPatcher.buildUserCaConfigAxml(allowCleartext = true)
        val nscXml = translateAxml(nscAxml)
        assertTrue("Expected network-security-config tag in:\n$nscXml", nscXml.contains("network-security-config"))
        assertTrue("Expected cleartextTrafficPermitted=true in:\n$nscXml", nscXml.contains("cleartextTrafficPermitted=\"true\""))
        assertTrue("Expected src=\"system\" in:\n$nscXml", nscXml.contains("src=\"system\""))
        assertTrue("Expected src=\"user\" in:\n$nscXml", nscXml.contains("src=\"user\""))
        assertTrue("Expected debug-overrides tag in:\n$nscXml", nscXml.contains("debug-overrides"))

        // Test Case B1: resources.arsc WITHOUT existing xml type
        val dirNoXml = tempFolder.newFolder("apk_no_xml")
        val manifestNoXml = File(dirNoXml, "AndroidManifest.xml").apply {
            writeBytes(buildSampleManifestAxml(includeSplitFlags = false))
        }
        File(dirNoXml, "resources.arsc").writeBytes(buildSampleArsc(includeExistingXmlType = false))
        val outNoXml = NetworkSecurityPatcher.applyUserCaTrust(dirNoXml, manifestNoXml)
        assertTrue("Expected userCaConfigured=true (new xml type), warnings=${outNoXml.warnings}", outNoXml.userCaConfigured)
        assertTrue(File(dirNoXml, "res/xml/gadgeter_nsc.xml").exists())
        val refId1 = AxmlPatcher.findNetworkSecurityConfigRefId(manifestNoXml)
        assertNotNull("Expected networkSecurityConfig ref in manifest", refId1)
        assertEquals(
            "res/xml/gadgeter_nsc.xml",
            NetworkSecurityPatcher.resolveResourceFilePath(File(dirNoXml, "resources.arsc").readBytes(), refId1!!)
        )

        // Test Case B2: resources.arsc WITH existing xml type (and qualifier config placed BEFORE default config)
        val dirWithXml = tempFolder.newFolder("apk_with_xml")
        val manifestWithXml = File(dirWithXml, "AndroidManifest.xml").apply {
            writeBytes(buildSampleManifestAxml(includeSplitFlags = false))
        }
        File(dirWithXml, "resources.arsc").writeBytes(buildSampleArsc(includeExistingXmlType = true))
        val outWithXml = NetworkSecurityPatcher.applyUserCaTrust(dirWithXml, manifestWithXml)
        assertTrue("Expected userCaConfigured=true (existing xml type), warnings=${outWithXml.warnings}", outWithXml.userCaConfigured)
        val refId2 = AxmlPatcher.findNetworkSecurityConfigRefId(manifestWithXml)
        assertNotNull(refId2)
        assertEquals(
            "res/xml/gadgeter_nsc.xml",
            NetworkSecurityPatcher.resolveResourceFilePath(File(dirWithXml, "resources.arsc").readBytes(), refId2!!)
        )
    }

    // --- Stage 7: PackageCloner side-by-side rewriting ---
    @Test
    fun stage7_packageClonerRewritesManifestSafely() {
        assertEquals(".gadget", PackageCloner.normalizeSuffix("gadget"))
        assertEquals(".my_clone", PackageCloner.normalizeSuffix(".My_Clone!"))
        assertNull(PackageCloner.normalizeSuffix("..."))

        val manifestFile = tempFolder.newFile("AndroidManifest_clone.xml")
        manifestFile.writeBytes(buildSampleManifestAxml(includeSplitFlags = false))

        val cloneRes = PackageCloner.clonePackage(manifestFile, "gadget")
        assertTrue("Expected clone success, err=${cloneRes.error}", cloneRes.modified)
        assertEquals("com.demo.app", cloneRes.oldPackageName)
        assertEquals("com.demo.app.gadget", cloneRes.newPackageName)
        assertEquals(1, cloneRes.rewrittenAuthorities)
        assertEquals(1, cloneRes.rewrittenPermissions)
        assertEquals(3, cloneRes.expandedComponents)

        val xml = translateAxml(manifestFile.readBytes())
        assertTrue("Expected new package in:\n$xml", xml.contains("package=\"com.demo.app.gadget\""))
        assertTrue("Expected expanded application name in:\n$xml", xml.contains("name=\"com.demo.app.MyApp\""))
        assertTrue("Expected expanded activity name in:\n$xml", xml.contains("name=\"com.demo.app.MainActivity\""))
        assertTrue("Expected expanded provider class in:\n$xml", xml.contains("name=\"com.demo.app.InitProvider\""))
        assertTrue(
            "Expected rewritten authorities in:\n$xml",
            xml.contains("authorities=\"com.demo.app.gadget.fileprovider;custom.authority.gadget\"")
        )
        assertTrue(
            "Expected rewritten custom permission in:\n$xml",
            xml.contains("name=\"com.demo.app.gadget.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION\"")
        )
        assertTrue("Expected android.permission.INTERNET untouched in:\n$xml", xml.contains("name=\"android.permission.INTERNET\""))

        // Idempotency check
        val secondRun = PackageCloner.clonePackage(manifestFile, "gadget")
        assertFalse(secondRun.modified)
    }

    // --- Pro Stage 1: XAPK manifest.json base detection + conflicts + binary Manifest Diff + JSON/TXT report ---
    @Test
    fun proStage1_splitBundleXapkMergeConflictsAndManifestDiff() {
        val work = tempFolder.newFolder("xapk_test")
        val beforeManifest = buildSampleManifestAxml(includeSplitFlags = true)

        val baseApk = File(work, "com.demo.app.apk")
        ZipOutputStream(FileOutputStream(baseApk)).use { z ->
            z.putNextEntry(ZipEntry("AndroidManifest.xml")); z.write(beforeManifest); z.closeEntry()
            z.putNextEntry(ZipEntry("classes.dex")); z.write("dex1".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("resources.arsc")); z.write("base-arsc".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("res/raw/shared.txt")); z.write("from-base".toByteArray()); z.closeEntry()
        }

        val splitAbi = File(work, "config.arm64_v8a.apk")
        ZipOutputStream(FileOutputStream(splitAbi)).use { z ->
            z.putNextEntry(ZipEntry("resources.arsc")); z.write("split-arsc".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("res/raw/shared.txt")); z.write("from-split".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("lib/arm64-v8a/libnative.so")); z.write(byteArrayOf(0x7F, 0x45, 0x4C, 0x46)); z.closeEntry()
        }

        val splitFeature = File(work, "split_feature.apk")
        ZipOutputStream(FileOutputStream(splitFeature)).use { z ->
            z.putNextEntry(ZipEntry("classes.dex")); z.write("dex2".toByteArray()); z.closeEntry()
        }

        val xapkBundle = File(work, "demo.xapk")
        val xapkManifestJson = """
            {
              "package_name": "com.demo.app",
              "split_apks": [
                {"file": "config.arm64_v8a.apk", "id": "config.arm64_v8a"},
                {"file": "com.demo.app.apk", "id": "base"},
                {"file": "split_feature.apk", "id": "split_feature"}
              ]
            }
        """.trimIndent()
        ZipOutputStream(FileOutputStream(xapkBundle)).use { z ->
            z.putNextEntry(ZipEntry("manifest.json")); z.write(xapkManifestJson.toByteArray()); z.closeEntry()
            listOf(baseApk, splitAbi, splitFeature).forEach { f ->
                z.putNextEntry(ZipEntry(f.name)); z.write(f.readBytes()); z.closeEntry()
            }
        }

        val bundleOut = File(work, "bundle_extract")
        val destOut = File(work, "merged_out")
        val mergeRes = top.wsdx233.gadgeter.patcher.SplitApkMerger.extractAndMergeBundle(
            bundleFile = xapkBundle,
            bundleDir = bundleOut,
            destDir = destOut,
            onLog = {}
        )
        assertEquals("xapk", mergeRes.detectedBundleType)
        assertEquals("com.demo.app.apk", mergeRes.baseApkFile.name)
        assertEquals(2, mergeRes.mergedSplitCount)
        assertEquals(1, mergeRes.mergedDexCount)
        assertEquals(1, mergeRes.mergedLibCount)
        assertEquals("from-base", File(destOut, "res/raw/shared.txt").readText())
        assertTrue(File(destOut, "classes2.dex").exists())
        assertTrue(File(destOut, "lib/arm64-v8a/libnative.so").exists())
        assertTrue(mergeRes.skippedConflicts.any { it.contains("resources.arsc") })
        assertTrue(mergeRes.skippedConflicts.any { it.contains("res/raw/shared.txt") })

        val manifestFile = File(destOut, "AndroidManifest.xml")
        assertTrue(AxmlPatcher.cleanSplitRequirements(manifestFile).modified)
        assertTrue(PackageCloner.clonePackage(manifestFile, ".clone").modified)
        val afterManifest = manifestFile.readBytes()

        val diff = top.wsdx233.gadgeter.patcher.ManifestDiffBuilder.buildDiff(beforeManifest, afterManifest)
        assertNull(diff.error)
        assertTrue("Expected added lines in diff", diff.addedCount > 0)
        assertTrue("Expected removed lines in diff", diff.removedCount > 0)
        val diffText = top.wsdx233.gadgeter.patcher.ManifestDiffBuilder.formatDiffAsText(diff, changesOnly = true)
        assertTrue(diffText.contains("com.demo.app.clone"))
        assertTrue(diffText.contains("isSplitRequired=\"false\""))

        val payload = top.wsdx233.gadgeter.patcher.ManifestDiffBuilder.DiagnosticPayload(
            timestampMillis = 1700000000000L,
            success = true,
            packageName = "com.demo.app.clone",
            appLabel = "Demo",
            versionName = "1.0",
            hookedClass = "com.demo.app.MyApp",
            hookMethod = "<clinit>()V",
            dexName = "classes.dex",
            injectedAbis = listOf("arm64-v8a"),
            bundleType = mergeRes.detectedBundleType,
            mergedSplitNames = mergeRes.splitNames,
            mergedDexCount = mergeRes.mergedDexCount,
            mergedLibCount = mergeRes.mergedLibCount,
            skippedConflicts = mergeRes.skippedConflicts,
            signatureSchemes = listOf("v2", "v3"),
            verified = true,
            logs = listOf("Line \"quoted\"", "Backslash \\ ok"),
            diff = diff
        )
        val txtReport = top.wsdx233.gadgeter.patcher.ManifestDiffBuilder.formatDiagnosticText(payload)
        assertTrue(txtReport.contains("Gadgeter Patch Diagnostics Report"))
        assertTrue(txtReport.contains("xapk"))

        val jsonReport = top.wsdx233.gadgeter.patcher.ManifestDiffBuilder.formatDiagnosticJson(payload)
        assertTrue(jsonReport.contains("\"bundleType\": \"xapk\""))
        assertTrue(jsonReport.contains("\\\"quoted\\\""))
        assertTrue(jsonReport.contains("\\\\ ok"))
    }

    // --- Pro Stage 2: Feasibility radar + safe try/catch wrapper assembled to real DEX + DEX class browser ---
    @Test
    fun proStage2_radarFeasibilitySafeWrapperSmaliAndDexBrowser() {
        val (highScore, highLevel, _) = top.wsdx233.gadgeter.patcher.ApkInspector.computeFeasibility(
            isBundle = false,
            splitCount = 0,
            dexCount = 1,
            abis = listOf("arm64-v8a"),
            applicationClass = "com.demo.app.MyApp",
            candidateCount = 2,
            packerHint = null,
            frameworks = emptyList()
        )
        assertEquals("HIGH", highLevel)
        assertTrue(highScore >= 85)

        val (lowScore, lowLevel, lowNotes) = top.wsdx233.gadgeter.patcher.ApkInspector.computeFeasibility(
            isBundle = false,
            splitCount = 0,
            dexCount = 1,
            abis = listOf("arm64-v8a"),
            applicationClass = null,
            candidateCount = 1,
            packerHint = "Google Pairip",
            frameworks = listOf("Flutter")
        )
        assertEquals("LOW", lowLevel)
        assertTrue(lowScore < 45)
        assertTrue(lowNotes.any { it.contains("Pairip") })
        assertTrue(lowNotes.any { it.contains("Flutter") })

        // Real Smali -> safe try/catch wrapper -> assemble to real DEX -> verify tryBlock -> browse via ApkInspector
        val smaliDir = tempFolder.newFolder("smali_stage2")
        val pkgDir = File(smaliDir, "com/demo/app").apply { mkdirs() }
        val smaliFile = File(pkgDir, "MainActivity.smali")
        smaliFile.writeText(
            """
            .class public Lcom/demo/app/MainActivity;
            .super Ljava/lang/Object;

            .method public constructor <init>()V
                .locals 0
                invoke-direct {p0}, Ljava/lang/Object;-><init>()V
                return-void
            .end method

            .method protected onCreate(Landroid/os/Bundle;)V
                .locals 0
                return-void
            .end method
            """.trimIndent()
        )

        val res = GadgetInjector.injectLoadLibraryWithFallback(
            smaliFile = smaliFile,
            libName = "frida-gadget",
            preferredMethod = "onCreate",
            safeWrapper = true
        )
        assertTrue("Expected safe onCreate hook success: ${res.reason}", res.success)
        assertEquals("onCreate(Landroid/os/Bundle;)V", res.hookMethod)
        val patchedText = smaliFile.readText()
        assertTrue(patchedText.contains(".catch Ljava/lang/UnsatisfiedLinkError;"))

        // Assemble into REAL DEX bytecode to prove our try/catch labels & registers are 100% valid
        val outDex = tempFolder.newFile("classes.dex")
        GadgetInjector.reassembleDex(smaliDir, outDex)
        assertTrue("Expected assembled DEX to be non-empty", outDex.length() > 0L)

        // Verify the compiled DEX actually contains the try/catch block for UnsatisfiedLinkError
        val dex = com.android.tools.smali.dexlib2.DexFileFactory.loadDexFile(
            outDex,
            com.android.tools.smali.dexlib2.Opcodes.getDefault()
        )
        val cls = dex.classes.first { it.type == "Lcom/demo/app/MainActivity;" }
        val onCreate = cls.virtualMethods.first { it.name == "onCreate" }
        val handlers = onCreate.implementation?.tryBlocks?.flatMap { it.exceptionHandlers }.orEmpty()
        assertTrue(
            "Expected UnsatisfiedLinkError handler in assembled DEX",
            handlers.any { it.exceptionType == "Ljava/lang/UnsatisfiedLinkError;" }
        )

        // Pack into APK and test ApkInspector.browseDexClasses()
        val testApk = tempFolder.newFile("stage2_test.apk")
        ZipOutputStream(FileOutputStream(testApk)).use { z ->
            z.putNextEntry(ZipEntry("classes.dex")); z.write(outDex.readBytes()); z.closeEntry()
        }
        val browse = kotlinx.coroutines.runBlocking {
            top.wsdx233.gadgeter.patcher.ApkInspector.browseDexClasses(
                apkFile = testApk,
                query = "MainActivity",
                preferredPackage = "com.demo.app",
                tempDir = tempFolder.newFolder("dex_browse_tmp")
            )
        }
        assertNull(browse.error)
        assertEquals(listOf("com.demo.app.MainActivity"), browse.classes)
    }

    // --- Pro Stage 3: Script Studio templates, syntax validator & IIFE multi-script chainer ---
    @Test
    fun proStage3_scriptStudioTemplatesValidatorAndChaining() {
        val engine = top.wsdx233.gadgeter.patcher.ScriptStudioEngine
        assertTrue(engine.templates.size >= 4)

        // Every built-in Frida JS template must pass static lexer validation cleanly
        engine.templates.forEach { tpl ->
            val v = engine.validateScript(tpl.code)
            assertTrue("Template ${tpl.id} failed validation: ${v.errorMessage} at line ${v.errorLine}", v.isValid)
        }

        // Chaining multiple scripts must isolate scopes in IIFEs and remain valid
        val chained = engine.mergeScripts(
            engine.templates.map { top.wsdx233.gadgeter.patcher.ScriptStudioEngine.NamedScript(it.title, it.code) }
        )
        assertTrue(chained.contains("(function () {"))
        assertTrue(chained.contains("SSL Unpinning"))
        assertTrue(chained.contains("Root Bypass"))
        assertTrue("Chained bundle should pass syntax validation", engine.validateScript(chained).isValid)

        // Error reporting with exact line numbers
        val badBrace = engine.validateScript("Java.perform(function () {\n  console.log('ok');\n")
        assertFalse(badBrace.isValid)
        assertEquals(1, badBrace.errorLine)

        val badString = engine.validateScript("var x = 1;\nvar s = \"unclosed;\n")
        assertFalse(badString.isValid)
        assertEquals(2, badString.errorLine)

        val badComment = engine.validateScript("var a = 1;\n/* never closed")
        assertFalse(badComment.isValid)
        assertEquals(2, badComment.errorLine)

        // Brackets inside strings & comments must NOT trigger false positives
        val trickyValid = engine.validateScript("var s = \"{[(]\"; // unclosed ) {\n/* ] } ) */ console.log(s);")
        assertTrue("Valid JS with brackets in strings/comments should pass: ${trickyValid.errorMessage}", trickyValid.isValid)
    }

    // --- Pro Stage 4: ELF64 PT_LOAD 16KB alignment check + Custom .so import + Vault ZIP export/import w/ SHA-256 verification ---
    @Test
    fun proStage4_elf16KbAlignmentAndVaultZipRoundTrip() {
        val vaultA = tempFolder.newFolder("vault_a")
        val vaultB = tempFolder.newFolder("vault_b")

        val so16kBytes = buildSyntheticElf64(machine = 183, ptLoadAlign = 16_384L) // arm64-v8a, 16KB aligned
        val so4kBytes = buildSyntheticElf64(machine = 62, ptLoadAlign = 4_096L)    // x86_64, 4KB aligned

        val import1 = top.wsdx233.gadgeter.gadget.GadgetDownloader.importCustomSoToDir(
            vaultA, "libcustom_hook.so", so16kBytes.inputStream()
        ).getOrThrow()
        assertEquals("arm64-v8a", import1.androidAbi)
        assertTrue("Expected 16KB aligned ELF", import1.is16KbAligned)
        assertEquals(16_384L, import1.minLoadAlignBytes)
        assertTrue(import1.isCustomLib)

        val import2 = top.wsdx233.gadgeter.gadget.GadgetDownloader.importCustomSoToDir(
            vaultA, "libfrida-gadget-17.0.0-x86_64.so", so4kBytes.inputStream()
        ).getOrThrow()
        assertEquals("x86_64", import2.androidAbi)
        assertFalse("Expected 4KB ELF not to be flagged 16KB aligned", import2.is16KbAligned)
        assertEquals(4_096L, import2.minLoadAlignBytes)
        assertFalse(import2.isCustomLib)

        // Reject non-ELF garbage
        val badImport = top.wsdx233.gadgeter.gadget.GadgetDownloader.importCustomSoToDir(
            vaultA, "fake.so", "not an elf binary at all!".repeat(4).toByteArray().inputStream()
        )
        assertTrue(badImport.isFailure)

        // Export vault A to ZIP with SHA-256 manifest
        val zipBytes = ByteArrayOutputStream()
        val exported = top.wsdx233.gadgeter.gadget.GadgetDownloader.exportVaultDirToZip(vaultA, zipBytes)
        assertEquals(2, exported)

        // Import clean ZIP into vault B
        val (imported, skipped) = top.wsdx233.gadgeter.gadget.GadgetDownloader.importVaultZipToDir(
            vaultB, zipBytes.toByteArray().inputStream()
        )
        assertEquals(2, imported)
        assertEquals(0, skipped)

        // Import tampered ZIP (mismatched SHA-256) into vault C -> must reject tampered binary!
        val tamperedZip = tempFolder.newFile("tampered_vault.zip")
        ZipOutputStream(FileOutputStream(tamperedZip)).use { z ->
            z.putNextEntry(ZipEntry("manifest_sha256.txt"))
            z.write("${"0".repeat(64)}  libtampered.so\n".toByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry("libtampered.so"))
            z.write(so16kBytes)
            z.closeEntry()
        }
        val vaultC = tempFolder.newFolder("vault_c")
        val (tImported, tSkipped) = top.wsdx233.gadgeter.gadget.GadgetDownloader.importVaultZipToDir(
            vaultC, tamperedZip.inputStream()
        )
        assertEquals(0, tImported)
        assertEquals(1, tSkipped)
    }

    // --- Pro Stage 5: Keystore Generator, Multi-Identity Profiles, Per-App Bindings & v1-v4 Verification ---
    @Test
    fun proStage5_keystoreGeneratorProfilesBindingsAndV1ToV4Signing() {
        val store = top.wsdx233.gadgeter.patcher.KeystoreProfileStore
        val signingDir = tempFolder.newFolder("signing_store_test")

        // Validation guards
        val invalidSpec = top.wsdx233.gadgeter.patcher.KeystoreProfileStore.GeneratedKeySpec(
            label = "Bad",
            alias = "bad",
            commonName = "",
            country = "USA",
            keySizeBits = 1024,
            validityYears = 99,
            password = "123"
        )
        assertNotNull(store.validateSpec(invalidSpec))

        // Generate RSA-2048 identity profile
        val p1 = store.generateAndSaveProfile(
            signingDir,
            top.wsdx233.gadgeter.patcher.KeystoreProfileStore.GeneratedKeySpec(
                label = "Research Lab",
                alias = "labkey",
                commonName = "Lab, Alpha",
                organization = "Gadgeter Labs",
                country = "sa",
                keySizeBits = 2048,
                validityYears = 10,
                password = store.generateRandomPassword(16)
            )
        ).getOrThrow()
        assertEquals(2048, p1.keySizeBits)
        assertEquals("labkey", p1.alias)
        assertEquals(store.SOURCE_GENERATED, p1.source)
        assertTrue(p1.subjectDn.contains("O=Gadgeter Labs"))
        assertTrue(p1.subjectDn.contains("C=SA"))
        assertTrue(store.getProfileFile(signingDir, p1).exists())

        // Import an external PKCS12 profile
        val extKs = tempFolder.newFile("external_test.p12")
        createTestPkcs12(extKs, "extpass123", "extalias")
        val p2 = store.importAndSaveProfile(
            signingDir = signingDir,
            sourceFile = extKs,
            displayName = "External Team Key",
            storeType = "PKCS12",
            storePassword = "extpass123",
            alias = "extalias",
            keyPassword = "extpass123"
        ).getOrThrow()
        assertEquals(store.SOURCE_IMPORTED, p2.source)
        assertEquals(2, store.listProfiles(signingDir).size)

        // Per-package bindings & fallback resolution
        assertTrue(store.setBinding(signingDir, "not a package", p1.id).isFailure)
        store.setBinding(signingDir, "com.demo.alpha", p1.id).getOrThrow()
        store.setBinding(signingDir, "com.demo.beta", p2.id).getOrThrow()

        val (idDirect, matchedDirect) = store.resolveProfileIdForPackage(
            signingDir, "com.demo.alpha", null, store.DEFAULT_PROFILE_ID
        )
        assertEquals(p1.id, idDirect)
        assertEquals("com.demo.alpha", matchedDirect)

        val (idFallback, matchedFallback) = store.resolveProfileIdForPackage(
            signingDir, "com.demo.beta.clone", "com.demo.beta", store.DEFAULT_PROFILE_ID
        )
        assertEquals(p2.id, idFallback)
        assertEquals("com.demo.beta", matchedFallback)

        val (idActive, matchedActive) = store.resolveProfileIdForPackage(
            signingDir, "com.unknown.app", null, p1.id
        )
        assertEquals(p1.id, idActive)
        assertNull(matchedActive)

        // Sign a real minimal APK with generated identity using v1/v2/v3 + v4 (.idsig)
        val unsignedApk = tempFolder.newFile("unsigned_s5.apk")
        ZipOutputStream(FileOutputStream(unsignedApk)).use { z ->
            z.putNextEntry(ZipEntry("AndroidManifest.xml"))
            z.write(buildSampleManifestAxml(includeSplitFlags = false))
            z.closeEntry()
        }
        val signedApk = tempFolder.newFile("signed_s5.apk")
        val idsigFile = tempFolder.newFile("signed_s5.apk.idsig")
        val entry = store.loadKeyEntry(
            store.getProfileFile(signingDir, p1),
            p1.storeType,
            p1.storePassword.toCharArray(),
            p1.alias,
            p1.keyPassword.toCharArray()
        )!!
        val signerConfig = com.android.apksig.ApkSigner.SignerConfig.Builder(
            "LABKEY", entry.first, listOf(entry.second)
        ).build()
        com.android.apksig.ApkSigner.Builder(listOf(signerConfig))
            .setCreatedBy("Gadgeter-Test")
            .setInputApk(unsignedApk)
            .setOutputApk(signedApk)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setV4SigningEnabled(true)
            .setV4SignatureOutputFile(idsigFile)
            .build()
            .sign()

        val verify = top.wsdx233.gadgeter.patcher.ApkSignerUtil.verifyApk(signedApk, idsigFile)
        assertTrue("Expected verified APK, errors=${verify.errors}", verify.isVerified)
        assertTrue(verify.v1Verified)
        assertTrue(verify.v2Verified)
        assertTrue(verify.v3Verified)
        assertTrue(verify.v4Verified)
        assertEquals(p1.sha256, verify.signerCertSha256)

        // Deleting a profile removes its file and cascades binding cleanup
        assertTrue(store.deleteProfile(signingDir, p1.id))
        assertFalse(store.getProfileFile(signingDir, p1).exists())
        assertEquals(1, store.listProfiles(signingDir).size)
        assertEquals(1, store.listBindings(signingDir).size)
        assertEquals("com.demo.beta", store.listBindings(signingDir).first().packageName)
    }

    // --- Pro Stage 6: Embedded Custom CA (DER/PEM), Domain Config Overrides & ARSC raw/xml Round-Trip ---
    @Test
    fun proStage6_embeddedCaDomainConfigAndNscRoundTrip() {
        val nsc = top.wsdx233.gadgeter.patcher.NetworkSecurityPatcher

        // Create a real self-signed X.509 certificate in DER form
        val ksFile = tempFolder.newFile("burp_ca_test.p12")
        createTestPkcs12(ksFile, "capass", "burpca")
        val ks = KeyStore.getInstance("PKCS12").apply {
            ksFile.inputStream().use { load(it, "capass".toCharArray()) }
        }
        val derCertBytes = ks.getCertificate("burpca").encoded

        // Inspect DER bytes -> normalized PEM
        val parsedDer = nsc.inspectAndNormalizeCertificate(derCertBytes).getOrThrow()
        assertEquals("TestUser", parsedDer.commonName)
        val pemText = String(parsedDer.pemBytes, Charsets.US_ASCII)
        assertTrue(pemText.startsWith("-----BEGIN CERTIFICATE-----\n"))
        assertTrue(pemText.endsWith("\n-----END CERTIFICATE-----\n"))
        val expectedB64 = java.util.Base64.getMimeEncoder(64, "\n".toByteArray(Charsets.US_ASCII)).encodeToString(derCertBytes)
        assertEquals("-----BEGIN CERTIFICATE-----\n$expectedB64\n-----END CERTIFICATE-----\n", pemText)
        assertTrue(parsedDer.sha256.contains(":"))

        // Inspect normalized PEM bytes -> identical SHA-256
        val parsedPem = nsc.inspectAndNormalizeCertificate(parsedDer.pemBytes).getOrThrow()
        assertEquals(parsedDer.sha256, parsedPem.sha256)

        // Reject garbage bytes
        assertTrue(nsc.inspectAndNormalizeCertificate("not a cert".toByteArray()).isFailure)

        // Domain parser normalization
        val domains = nsc.parseDomains("https://API.Example.com:8443/v1, *.staging.local\ninternal.test; !!!bad!!!")
        assertEquals(listOf("api.example.com", "staging.local", "internal.test"), domains)

        // Full applyUserCaTrust on real minimal unzipped APK with embedded CA + domain overrides
        val unzippedDir = tempFolder.newFolder("nsc_pro6_apk")
        val manifestFile = File(unzippedDir, "AndroidManifest.xml").apply {
            writeBytes(buildSampleManifestAxml(includeSplitFlags = false))
        }
        val arscFile = File(unzippedDir, "resources.arsc").apply {
            writeBytes(buildSampleArsc(includeExistingXmlType = true))
        }

        val outcome = nsc.applyUserCaTrust(
            unzippedDir = unzippedDir,
            manifestFile = manifestFile,
            options = top.wsdx233.gadgeter.patcher.NetworkSecurityPatcher.NetworkSecurityOptions(
                allowCleartext = true,
                customCaBytes = derCertBytes,
                domains = listOf("api.example.com", "*.staging.local")
            )
        )
        assertTrue("Expected userCaConfigured, warnings=${outcome.warnings}", outcome.userCaConfigured)
        assertTrue("Expected customCaEmbedded, warnings=${outcome.warnings}", outcome.customCaEmbedded)
        assertEquals(listOf("api.example.com", "staging.local"), outcome.configuredDomains)

        // Verify res/raw/gadgeter_ca.pem was written and parses back as valid PEM cert
        val embeddedCertFile = File(unzippedDir, nsc.EMBEDDED_CA_RES_PATH)
        assertTrue(embeddedCertFile.exists())
        val roundTrippedCert = nsc.inspectAndNormalizeCertificate(embeddedCertFile.readBytes()).getOrThrow()
        assertEquals(parsedDer.sha256, roundTrippedCert.sha256)

        // Verify compiled XML parses cleanly via BinaryXmlParser and contains domain-config + exact domain text nodes
        val nscXmlFile = File(unzippedDir, "res/xml/gadgeter_nsc.xml")
        assertTrue(nscXmlFile.exists())
        val decodedNsc = translateAxml(nscXmlFile.readBytes())
        assertTrue(decodedNsc.contains("network-security-config"))
        assertTrue(decodedNsc.contains("domain-config"))
        assertTrue(decodedNsc.contains("includeSubdomains"))

        // Verify the embedded @raw/gadgeter_ca resourceId in gadgeter_nsc.xml resolves back to res/raw/gadgeter_ca.pem
        val caResIdHex = Regex("""resourceId:0x([0-9a-fA-F]+)""").find(decodedNsc)?.groupValues?.getOrNull(1)
        assertNotNull("Expected @raw/gadgeter_ca reference in decoded NSC:\n$decodedNsc", caResIdHex)
        val caResId = caResIdHex!!.toLong(16).toInt()
        assertEquals(nsc.EMBEDDED_CA_RES_PATH, nsc.resolveResourceFilePath(arscFile.readBytes(), caResId))

        // Directly verify the binary RES_XML_CDATA_TYPE (0x0104) chunks inside gadgeter_nsc.xml
        // (note: apk-parser 2.6.10 has a known bug where readXmlCData() omits calling xmlStreamer.onCData).
        val nscBuf = ByteBuffer.wrap(nscXmlFile.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val poolOff = nscBuf.getShort(2).toInt() and 0xFFFF
        val poolCount = nscBuf.getInt(poolOff + 8)
        val poolStringsStart = poolOff + nscBuf.getInt(poolOff + 20)
        val poolStrings = (0 until poolCount).map { idx ->
            val rel = nscBuf.getInt(poolOff + 28 + idx * 4)
            val pos = poolStringsStart + rel
            val charLen = nscBuf.getShort(pos).toInt() and 0xFFFF
            String(nscXmlFile.readBytes(), pos + 2, charLen * 2, Charsets.UTF_16LE)
        }
        val cdataTexts = mutableListOf<String>()
        var scanOff = poolOff + nscBuf.getInt(poolOff + 4)
        val totalLen = nscBuf.getInt(4)
        while (scanOff + 8 <= totalLen) {
            val cType = nscBuf.getShort(scanOff).toInt() and 0xFFFF
            val cHeader = nscBuf.getShort(scanOff + 2).toInt() and 0xFFFF
            val cSize = nscBuf.getInt(scanOff + 4)
            if (cType == 0x0104) {
                assertEquals(16, cHeader)
                assertEquals(28, cSize)
                val textIdx = nscBuf.getInt(scanOff + 16)
                val typedType = nscBuf.get(scanOff + 23).toInt() and 0xFF
                val typedData = nscBuf.getInt(scanOff + 24)
                assertEquals(0x03, typedType)
                assertEquals(textIdx, typedData)
                cdataTexts.add(poolStrings[textIdx])
            }
            scanOff += cSize
        }
        assertEquals(listOf("api.example.com", "staging.local"), cdataTexts)

        // Verify AndroidManifest.xml now references the newly registered @xml/gadgeter_nsc
        val nscRefId = AxmlPatcher.findNetworkSecurityConfigRefId(manifestFile)
        assertNotNull(nscRefId)
        assertEquals("res/xml/gadgeter_nsc.xml", nsc.resolveResourceFilePath(arscFile.readBytes(), nscRefId!!))
    }

    // --- Pro Stage 7: Deep Clone Studio (label, version, conflict cleanup, task/process isolation & icon replacement) ---
    @Test
    fun proStage7_deepCloneLabelVersionConflictsAndIconReplacement() {
        val deepClone = top.wsdx233.gadgeter.patcher.DeepCloneEngine
        val unzippedDir = tempFolder.newFolder("deep_clone_s7_apk")
        val manifestFile = File(unzippedDir, "AndroidManifest.xml").apply {
            writeBytes(buildDeepCloneTestManifestAxml())
        }
        val arscFile = File(unzippedDir, "resources.arsc").apply {
            writeBytes(buildSampleArsc(includeExistingXmlType = true))
        }

        // First reject invalid (non-PNG) icon bytes cleanly
        val invalidIconRes = deepClone.applyCustomLauncherIcon(
            unzippedDir, manifestFile, "not a png".toByteArray()
        )
        assertFalse(invalidIconRes.first)

        // Step 1: Clone package name via PackageCloner
        val pkgResult = top.wsdx233.gadgeter.patcher.PackageCloner.clonePackage(manifestFile, ".clone")
        assertTrue("Expected package clone success, err=${pkgResult.error}", pkgResult.modified)
        assertEquals("com.demo.app.clone", pkgResult.newPackageName)

        // Step 2: Apply Deep Clone Studio edits including valid minimal PNG launcher icon
        val minimalPng = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
            0x89.toByte(), 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E,
            0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
        )
        val outcome = deepClone.applyDeepClone(
            unzippedDir = unzippedDir,
            manifestFile = manifestFile,
            oldPackageName = "com.demo.app",
            newPackageName = "com.demo.app.clone",
            options = top.wsdx233.gadgeter.patcher.DeepCloneEngine.DeepCloneOptions(
                suffix = ".clone",
                newAppLabel = "Demo Clone",
                newVersionName = "2.5.0-clone",
                newVersionCode = 250,
                stripSharedUserId = true,
                isolateTaskAndProcess = true,
                customIconPngBytes = minimalPng
            )
        )
        assertTrue("Expected modified=true, warnings=${outcome.warnings}", outcome.modified)
        assertTrue("Expected strippedSharedUserId=true", outcome.strippedSharedUserId)
        assertTrue("Expected iconReplaced=true, warnings=${outcome.warnings}", outcome.iconReplaced)
        assertEquals(1, outcome.isolatedAffinities)
        assertEquals(1, outcome.isolatedProcesses)

        // Verify decoded manifest XML
        val decodedXml = translateAxml(manifestFile.readBytes())
        assertFalse("sharedUserId should be stripped:\n$decodedXml", decodedXml.contains("sharedUserId"))
        assertTrue("Expected versionCode=250:\n$decodedXml", decodedXml.contains("versionCode=\"250\""))
        assertTrue("Expected versionName=2.5.0-clone:\n$decodedXml", decodedXml.contains("versionName=\"2.5.0-clone\""))
        assertTrue("Expected label=Demo Clone:\n$decodedXml", decodedXml.contains("label=\"Demo Clone\""))
        assertTrue("Expected isolated taskAffinity:\n$decodedXml", decodedXml.contains("taskAffinity=\"com.demo.app.clone\""))
        assertTrue("Expected isolated global process:\n$decodedXml", decodedXml.contains("process=\"com.demo.global.clone\""))
        assertTrue("Expected private :remote process preserved:\n$decodedXml", decodedXml.contains("process=\":remote\""))

        // Verify new icon PNG was written and both icon + roundIcon resolve to it via resources.arsc
        val iconFile = File(unzippedDir, deepClone.CLONE_ICON_RES_PATH)
        assertTrue("Expected custom icon PNG at ${iconFile.path}", iconFile.exists())
        org.junit.Assert.assertArrayEquals(minimalPng, iconFile.readBytes())

        val iconResId = AxmlPatcher.findApplicationAttrRefId(manifestFile, "icon", AxmlPatcher.RES_ID_ICON)
        val roundIconResId = AxmlPatcher.findApplicationAttrRefId(manifestFile, "roundIcon", AxmlPatcher.RES_ID_ROUND_ICON)
        assertNotNull("Expected android:icon reference", iconResId)
        assertNotNull("Expected android:roundIcon reference", roundIconResId)
        assertEquals(iconResId, roundIconResId)
        val resolvedIconPath = top.wsdx233.gadgeter.patcher.NetworkSecurityPatcher
            .resolveResourceFilePath(arscFile.readBytes(), iconResId!!)
        assertEquals(deepClone.CLONE_ICON_RES_PATH, resolvedIconPath)
    }

    // --- Wave 2 Stage 1: Smali Micro-Patcher Engine (real Smali -> DEX -> patch -> disassemble round-trip) ---
    @Test
    fun wave2Stage1_smaliMicroPatcherRealDexAndCustomRules() {
        val engine = top.wsdx233.gadgeter.patcher.SmaliPatchEngine
        val unzippedDir = tempFolder.newFolder("w2s1_unzipped")
        val workDir = tempFolder.newFolder("w2s1_work")
        val smaliSrcDir = tempFolder.newFolder("w2s1_smali_src")

        // Build a real DEX file from Smali covering Window.addFlags/setFlags, SurfaceView.setSecure,
        // startup class, and a custom string rule target
        val appDir = File(smaliSrcDir, "com/demo").apply { mkdirs() }
        File(appDir, "MyApp.smali").writeText(
            """
            .class public Lcom/demo/MyApp;
            .super Landroid/app/Application;

            .method public constructor <init>()V
                .locals 0
                invoke-direct {p0}, Landroid/app/Application;-><init>()V
                return-void
            .end method
            """.trimIndent()
        )
        File(appDir, "SecureScreen.smali").writeText(
            """
            .class public Lcom/demo/SecureScreen;
            .super Ljava/lang/Object;

            .method public lockWindow(Landroid/view/Window;Landroid/view/SurfaceView;)V
                .locals 2
                const/16 v0, 0x2000
                const/16 v1, 0x2000
                invoke-virtual {p1, v0}, Landroid/view/Window;->addFlags(I)V
                invoke-virtual {p1, v0, v1}, Landroid/view/Window;->setFlags(II)V
                const/4 v0, 0x1
                invoke-virtual {p2, v0}, Landroid/view/SurfaceView;->setSecure(Z)V
                return-void
            .end method

            .method public getFlag()Ljava/lang/String;
                .locals 1
                const-string v0, "original_flag"
                return-object v0
            .end method
            """.trimIndent()
        )

        val classesDex = File(unzippedDir, "classes.dex")
        top.wsdx233.gadgeter.patcher.GadgetInjector.reassembleDex(smaliSrcDir, classesDex, apiLevel = 26)
        assertTrue(classesDex.exists() && classesDex.length() > 0L)

        // Verify escaped TSV config persistence round-trip
        val cfgFile = tempFolder.newFile("smali_cfg.db")
        val cfg = top.wsdx233.gadgeter.patcher.SmaliPatchEngine.PatcherConfig(
            enabledModuleIds = setOf(
                engine.MODULE_DISABLE_FLAG_SECURE,
                engine.MODULE_DISABLE_SURFACE_SECURE,
                engine.MODULE_ENABLE_WEBVIEW_DEBUG,
                engine.MODULE_STARTUP_LOGCAT
            ),
            startupLogTag = "GadgeterTest",
            startupLogMessage = "Wave2\tStage1\nActive",
            customRules = listOf(
                top.wsdx233.gadgeter.patcher.SmaliPatchEngine.CustomSmaliRule(
                    id = "r1",
                    name = "Flip Flag",
                    classFilter = "SecureScreen",
                    findPattern = "\"original_flag\"",
                    replaceWith = "\"patched_flag\"",
                    useRegex = false,
                    enabled = true
                )
            )
        )
        engine.saveConfig(cfgFile, cfg)
        val loadedCfg = engine.loadConfig(cfgFile)
        assertEquals(cfg, loadedCfg)
        assertEquals(5, loadedCfg.activeCount())

        // Execute real multi-DEX Smali Micro-Patcher
        val outcome = engine.applyModulesToUnzippedApk(
            unzippedDir = unzippedDir,
            workDir = workDir,
            startupClassName = "com.demo.MyApp",
            config = loadedCfg
        )
        assertEquals("Expected no warnings, got: ${outcome.warnings}", 0, outcome.warnings.size)
        assertEquals(1, outcome.modifiedDexCount)
        assertEquals(2, outcome.appliedByModule[engine.MODULE_DISABLE_FLAG_SECURE])
        assertEquals(1, outcome.appliedByModule[engine.MODULE_DISABLE_SURFACE_SECURE])
        assertEquals(1, outcome.appliedByModule[engine.MODULE_ENABLE_WEBVIEW_DEBUG])
        assertEquals(1, outcome.appliedByModule[engine.MODULE_STARTUP_LOGCAT])
        assertEquals(1, outcome.appliedByModule["custom:Flip Flag"])

        // Disassemble patched classes.dex and verify every single Dalvik instruction survived cleanly
        val verifyDir = tempFolder.newFolder("w2s1_verify")
        top.wsdx233.gadgeter.patcher.GadgetInjector.disassembleDex(classesDex, verifyDir, apiLevel = 26)
        val patchedApp = File(verifyDir, "com/demo/MyApp.smali").readText()
        val patchedScreen = File(verifyDir, "com/demo/SecureScreen.smali").readText()

        assertTrue("Expected WebView debug in MyApp:\n$patchedApp",
            patchedApp.contains("Landroid/webkit/WebView;->setWebContentsDebuggingEnabled(Z)V"))
        assertTrue("Expected Logcat beacon in MyApp:\n$patchedApp",
            patchedApp.contains("Landroid/util/Log;->i(Ljava/lang/String;Ljava/lang/String;)I"))
        assertTrue("Expected GadgeterTest tag:\n$patchedApp",
            patchedApp.contains("\"GadgeterTest\""))
        assertTrue("Expected FLAG_SECURE mask:\n$patchedScreen",
            patchedScreen.contains("and-int/lit16 v0, v0, -0x2001"))
        assertTrue("Expected SurfaceView.setSecure(false):\n$patchedScreen",
            patchedScreen.contains("const/4 v2, 0x0") &&
                patchedScreen.contains("invoke-virtual {p2, v2}, Landroid/view/SurfaceView;->setSecure(Z)V"))
        assertTrue("Expected custom rule replacement:\n$patchedScreen",
            patchedScreen.contains("\"patched_flag\"") && !patchedScreen.contains("\"original_flag\""))

        // Idempotency check: verify re-running does not double-mask FLAG_SECURE or double-inject WebView/Logcat
        val secondPass = engine.applyModulesToUnzippedApk(
            unzippedDir = unzippedDir,
            workDir = workDir,
            startupClassName = "com.demo.MyApp",
            config = loadedCfg
        )
        assertEquals(0, secondPass.warnings.size)
        assertEquals(0, secondPass.appliedByModule[engine.MODULE_DISABLE_FLAG_SECURE] ?: 0)
        assertEquals(0, secondPass.appliedByModule["custom:Flip Flag"] ?: 0)
    }

    // --- Wave 2 Stage 2: Universal Payload Lab (Multi-.so, Extra DEX, safe assets/ overlays & ZIP import) ---
    @Test
    fun wave2Stage2_payloadLabMultiSoExtraDexAndOverlays() {
        val lab = top.wsdx233.gadgeter.patcher.PayloadLabEngine

        // 1. Strict path traversal & scope validation
        assertEquals("assets/cfg/test.json", lab.normalizeOverlayPath("/assets/cfg/test.json"))
        assertEquals("res/raw/tone.ogg", lab.normalizeOverlayPath("res\\raw\\tone.ogg"))
        assertNull(lab.normalizeOverlayPath("../evil.so"))
        assertNull(lab.normalizeOverlayPath("assets/../secret.txt"))
        assertNull(lab.normalizeOverlayPath("lib/arm64-v8a/libhack.so"))
        assertNull(lab.normalizeOverlayPath("assets/"))

        val unzippedDir = tempFolder.newFolder("w2s2_unzipped")
        val workDir = tempFolder.newFolder("w2s2_work")
        val storageDir = tempFolder.newFolder("w2s2_store")

        // Create existing asset to test DELETE rule
        val deleteTarget = File(unzippedDir, "assets/remove_me.txt").apply {
            parentFile?.mkdirs()
            writeText("legacy")
        }

        // Build host classes.dex (com.demo.MyApp) and extra helper.dex (com.helper.Init->boot()V)
        val hostSmali = tempFolder.newFolder("w2s2_host_smali")
        File(hostSmali, "com/demo").apply { mkdirs() }.let { d ->
            File(d, "MyApp.smali").writeText(
                """
                .class public Lcom/demo/MyApp;
                .super Landroid/app/Application;
                .method public constructor <init>()V
                    .locals 0
                    invoke-direct {p0}, Landroid/app/Application;-><init>()V
                    return-void
                .end method
                """.trimIndent()
            )
        }
        top.wsdx233.gadgeter.patcher.GadgetInjector.reassembleDex(hostSmali, File(unzippedDir, "classes.dex"), apiLevel = 26)

        val helperSmali = tempFolder.newFolder("w2s2_helper_smali")
        File(helperSmali, "com/helper").apply { mkdirs() }.let { d ->
            File(d, "Init.smali").writeText(
                """
                .class public Lcom/helper/Init;
                .super Ljava/lang/Object;
                .method public static boot()V
                    .locals 0
                    return-void
                .end method
                """.trimIndent()
            )
        }
        val helperDexFile = File(storageDir, "helper.dex")
        top.wsdx233.gadgeter.patcher.GadgetInjector.reassembleDex(helperSmali, helperDexFile, apiLevel = 26)
        val dexCheck = lab.inspectDexFile(helperDexFile)
        assertTrue(dexCheck.isValid)
        assertEquals(1, dexCheck.classCount)

        // Create valid 16KB-aligned arm64-v8a ELF64 .so and an invalid non-ELF .so
        val validSo = File(storageDir, "libmyhook.so").apply {
            writeBytes(buildSyntheticElf64(machine = 183, ptLoadAlign = 16_384L))
        }
        val badSo = File(storageDir, "libbroken.so").apply { writeText("not an elf") }
        val overlaySrc = File(storageDir, "custom.json").apply { writeText("{\"enabled\":true}") }

        // Test ZIP overlay import skipping unsafe entries
        val ovZip = File(storageDir, "overlay.zip")
        ZipOutputStream(FileOutputStream(ovZip)).use { z ->
            z.putNextEntry(ZipEntry("assets/from_zip.txt"))
            z.write("zip-ok".toByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry("lib/arm64-v8a/blocked.so"))
            z.write("nope".toByteArray())
            z.closeEntry()
        }
        val (zipImported, zipSkipped) = lab.importOverlayZip(ovZip, File(storageDir, "ov_unpacked")) { "zip1" }
        assertEquals(1, zipImported.size)
        assertEquals(1, zipSkipped)
        assertEquals("assets/from_zip.txt", zipImported.first().targetPath)

        // Build config & verify TSV round-trip
        val cfg = top.wsdx233.gadgeter.patcher.PayloadLabEngine.PayloadLabConfig(
            extraSos = listOf(
                top.wsdx233.gadgeter.patcher.PayloadLabEngine.ExtraSoEntry(
                    id = "s1", fileName = "libmyhook.so", abi = "arm64-v8a",
                    storedPath = validSo.absolutePath, autoLoad = true, safeWrapper = true, is16KbAligned = true
                ),
                top.wsdx233.gadgeter.patcher.PayloadLabEngine.ExtraSoEntry(
                    id = "s2", fileName = "libbroken.so", abi = "arm64-v8a",
                    storedPath = badSo.absolutePath, autoLoad = true, safeWrapper = true, is16KbAligned = false
                )
            ),
            extraDexes = listOf(
                top.wsdx233.gadgeter.patcher.PayloadLabEngine.ExtraDexEntry(
                    id = "d1", fileName = "helper.dex", storedPath = helperDexFile.absolutePath,
                    enabled = true, classCount = 1, startupClassName = "com.helper.Init", startupMethodName = "boot()V"
                )
            ),
            overlays = listOf(
                top.wsdx233.gadgeter.patcher.PayloadLabEngine.OverlayEntry(
                    id = "o1", targetPath = "assets/cfg/custom.json",
                    storedPath = overlaySrc.absolutePath,
                    action = top.wsdx233.gadgeter.patcher.PayloadLabEngine.OverlayAction.ADD_OR_REPLACE
                ),
                top.wsdx233.gadgeter.patcher.PayloadLabEngine.OverlayEntry(
                    id = "o2", targetPath = "assets/remove_me.txt",
                    action = top.wsdx233.gadgeter.patcher.PayloadLabEngine.OverlayAction.DELETE
                )
            ) + zipImported,
            loadOrderMode = top.wsdx233.gadgeter.patcher.PayloadLabEngine.LoadOrderMode.CUSTOM_SO_FIRST
        )
        val cfgFile = tempFolder.newFile("payload_lab.db")
        lab.saveConfig(cfgFile, cfg)
        assertEquals(cfg, lab.loadConfig(cfgFile))

        // Execute Payload Lab against unzipped APK
        val outcome = lab.applyToUnzippedApk(
            unzippedDir = unzippedDir,
            workDir = workDir,
            startupClassName = "com.demo.MyApp",
            config = cfg
        )
        assertEquals(1, outcome.injectedSoCount)
        assertEquals(listOf("arm64-v8a/libmyhook.so"), outcome.injectedSoNames)
        assertEquals(1, outcome.injectedDexCount)
        assertEquals(listOf("classes2.dex"), outcome.assignedDexNames)
        assertEquals(2, outcome.addedOverlayCount)
        assertEquals(1, outcome.deletedOverlayCount)
        assertEquals("Expected 1 warning for bad ELF .so, got: ${outcome.warnings}", 1, outcome.warnings.size)

        // Verify files on disk
        assertTrue(File(unzippedDir, "lib/arm64-v8a/libmyhook.so").exists())
        assertFalse(File(unzippedDir, "lib/arm64-v8a/libbroken.so").exists())
        assertTrue(File(unzippedDir, "classes2.dex").exists())
        assertTrue(File(unzippedDir, "assets/cfg/custom.json").exists())
        assertEquals("{\"enabled\":true}", File(unzippedDir, "assets/cfg/custom.json").readText())
        assertEquals("zip-ok", File(unzippedDir, "assets/from_zip.txt").readText())
        assertFalse(deleteTarget.exists())

        // Verify host classes.dex now calls loadLibrary("myhook") AND Lcom/helper/Init;->boot()V safely
        val verifyDir = tempFolder.newFolder("w2s2_verify")
        top.wsdx233.gadgeter.patcher.GadgetInjector.disassembleDex(File(unzippedDir, "classes.dex"), verifyDir, apiLevel = 26)
        val appSmali = File(verifyDir, "com/demo/MyApp.smali").readText()
        assertTrue("Expected myhook loadLibrary:\n$appSmali", appSmali.contains("\"myhook\""))
        assertTrue("Expected UnsatisfiedLinkError wrapper:\n$appSmali", appSmali.contains("Ljava/lang/UnsatisfiedLinkError;"))
        assertTrue("Expected extra DEX bootstrap hook:\n$appSmali", appSmali.contains("Lcom/helper/Init;->boot()V"))
        assertTrue("Expected Throwable wrapper:\n$appSmali", appSmali.contains("Ljava/lang/Throwable;"))
    }

    @Test
    fun wave2Stage3_manifestSurgeonFlagsSdkPermsExportedAndSchemes() {
        val surgeon = top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine
        val manifestBytes = buildSurgeonTestManifestAxml()
        val manifestFile = tempFolder.newFile("surgeon_AndroidManifest.xml").apply {
            writeBytes(manifestBytes)
        }

        val initialSnapshot = surgeon.inspectManifest(manifestBytes)
        assertEquals("com.demo.app", initialSnapshot.packageName)
        assertEquals(21, initialSnapshot.minSdkVersion)
        assertEquals(33, initialSnapshot.targetSdkVersion)
        assertEquals(true, initialSnapshot.allowBackup)
        assertEquals(false, initialSnapshot.usesCleartextTraffic)
        assertTrue(initialSnapshot.permissions.contains("android.permission.CAMERA"))
        assertTrue(initialSnapshot.permissions.contains("android.permission.INTERNET"))
        assertTrue(initialSnapshot.deepLinkSchemes.contains("demo"))

        val cfg = top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine.SurgeonConfig(
            allowBackup = top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine.TriStateFlag.FORCE_FALSE,
            usesCleartextTraffic = top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine.TriStateFlag.FORCE_TRUE,
            overrideMinSdk = 24,
            overrideTargetSdk = 35,
            removedPermissions = setOf("android.permission.CAMERA"),
            addedPermissions = setOf("android.permission.VIBRATE"),
            exportedOverrides = mapOf(
                ".MainActivity" to true,
                ".SecretService" to true
            ),
            deepLinkRewrites = listOf(top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine.DeepLinkRewrite("demo", "demolab"))
        )

        val cfgFile = tempFolder.newFile("manifest_surgeon.db")
        surgeon.saveConfig(cfgFile, cfg)
        assertEquals(cfg, surgeon.loadConfig(cfgFile))

        val outcome = surgeon.applyToManifest(manifestFile, cfg)
        assertTrue("Expected manifest to be modified: $outcome", outcome.modified)
        assertEquals(1, outcome.removedPermCount)
        assertEquals(1, outcome.addedPermCount)
        assertEquals(2, outcome.toggledExportedCount)
        assertEquals(1, outcome.rewrittenSchemesCount)

        val patchedBytes = manifestFile.readBytes()
        val after = surgeon.inspectManifest(patchedBytes)
        assertEquals(false, after.allowBackup)
        assertEquals(true, after.usesCleartextTraffic)
        assertEquals(24, after.minSdkVersion)
        assertEquals(35, after.targetSdkVersion)
        assertFalse(after.permissions.contains("android.permission.CAMERA"))
        assertTrue(after.permissions.contains("android.permission.INTERNET"))
        assertTrue(after.permissions.contains("android.permission.VIBRATE"))
        val mainAct = after.components.firstOrNull { it.name == ".MainActivity" }
        val secretSvc = after.components.firstOrNull { it.name == ".SecretService" }
        assertEquals(true, mainAct?.exported)
        assertEquals(true, secretSvc?.exported)
        assertTrue(after.deepLinkSchemes.contains("demolab"))
        assertFalse(after.deepLinkSchemes.contains("demo"))

        // Verify resulting binary AXML still parses cleanly with apk-parser's BinaryXmlParser
        val xml = translateAxml(patchedBytes)
        assertTrue(xml.contains("android.permission.VIBRATE"))
        assertFalse(xml.contains("android.permission.CAMERA"))
        assertTrue(xml.contains("demolab"))
    }

    @Test
    fun wave2Stage4_gpackRecipeRoundTripZipSlipGuardAndBatchQueue() = kotlinx.coroutines.runBlocking {
        val engine = top.wsdx233.gadgeter.patcher.GpackRecipeEngine
        val srcDir = tempFolder.newFolder("w2s4_src")
        val soFile = File(srcDir, "libtest.so").apply { writeBytes(buildSyntheticElf64(183, 16384L)) }
        val overlayFile = File(srcDir, "custom.json").apply { writeText("{\"k\":1}") }

        val originalBundle = top.wsdx233.gadgeter.patcher.GpackRecipeEngine.RecipeBundle(
            meta = top.wsdx233.gadgeter.patcher.GpackRecipeEngine.RecipeMeta(
                name = "QA Debug Pack",
                description = "Full test recipe",
                sourceType = 0,
                fridaVersion = "17.7.3",
                rawSoName = "libcustom.so",
                archMode = 1,
                manualArchs = listOf("arm64-v8a", "armeabi-v7a"),
                forceExtractNativeLibs = true,
                enableDebuggable = true,
                trustUserCerts = true,
                nscDomainsText = "api.example.com",
                autoSslUnpin = true,
                clonePackageEnabled = true,
                clonePackageSuffix = ".qa",
                cloneAppLabel = "Demo QA",
                cloneVersionName = "2.0",
                cloneVersionCode = "20",
                attachedScriptName = "hook.js",
                preferredKeystoreLabel = "Team QA",
                preferredKeystoreSha256 = "AA:BB:CC"
            ),
            gadgetConfigJson = "{\"interaction\":{\"type\":\"listen\",\"port\":27042}}",
            scriptCode = "console.log('ready');",
            customCaPem = "-----BEGIN CERTIFICATE-----\nTEST\n-----END CERTIFICATE-----".toByteArray(),
            cloneIconPngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
            smaliConfig = top.wsdx233.gadgeter.patcher.SmaliPatchEngine.PatcherConfig(
                enabledModuleIds = setOf(
                    top.wsdx233.gadgeter.patcher.SmaliPatchEngine.MODULE_DISABLE_FLAG_SECURE,
                    top.wsdx233.gadgeter.patcher.SmaliPatchEngine.MODULE_ENABLE_WEBVIEW_DEBUG
                )
            ),
            payloadConfig = top.wsdx233.gadgeter.patcher.PayloadLabEngine.PayloadLabConfig(
                extraSos = listOf(
                    top.wsdx233.gadgeter.patcher.PayloadLabEngine.ExtraSoEntry(
                        id = "s1", fileName = "libtest.so", abi = "arm64-v8a", storedPath = soFile.absolutePath
                    )
                ),
                overlays = listOf(
                    top.wsdx233.gadgeter.patcher.PayloadLabEngine.OverlayEntry(
                        id = "o1", targetPath = "assets/custom.json",
                        storedPath = overlayFile.absolutePath,
                        action = top.wsdx233.gadgeter.patcher.PayloadLabEngine.OverlayAction.ADD_OR_REPLACE
                    ),
                    top.wsdx233.gadgeter.patcher.PayloadLabEngine.OverlayEntry(
                        id = "o2", targetPath = "assets/old.txt",
                        action = top.wsdx233.gadgeter.patcher.PayloadLabEngine.OverlayAction.DELETE
                    )
                )
            ),
            surgeonConfig = top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine.SurgeonConfig(
                allowBackup = top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine.TriStateFlag.FORCE_FALSE,
                removedPermissions = setOf("android.permission.CAMERA")
            )
        )

        val gpackFile = tempFolder.newFile("qa_pack.gpack")
        val exportSummary = engine.exportGpack(originalBundle, gpackFile)
        assertTrue(exportSummary.entryCount >= 8)
        assertEquals(2, exportSummary.includedPayloadFiles)

        // Ensure no private key material is packaged
        java.util.zip.ZipFile(gpackFile).use { zip ->
            val names = zip.entries().toList().map { it.name }
            assertFalse(names.any { it.endsWith(".p12") || it.endsWith(".jks") || it.endsWith(".bks") || it.contains("password") })
            assertTrue(names.contains("recipe.tsv"))
            assertTrue(names.contains("manifest_surgeon/config.db"))
        }

        // Round-trip import into clean folder
        val extractDir = tempFolder.newFolder("w2s4_imported")
        val imported = engine.importGpack(gpackFile, extractDir)
        assertEquals("QA Debug Pack", imported.bundle.meta.name)
        assertEquals("libcustom.so", imported.bundle.meta.rawSoName)
        assertEquals(listOf("arm64-v8a", "armeabi-v7a"), imported.bundle.meta.manualArchs)
        assertEquals("Team QA", imported.bundle.meta.preferredKeystoreLabel)
        assertEquals("console.log('ready');", imported.bundle.scriptCode)
        assertTrue(
            imported.bundle.smaliConfig.enabledModuleIds.contains(
                top.wsdx233.gadgeter.patcher.SmaliPatchEngine.MODULE_DISABLE_FLAG_SECURE
            )
        )
        assertEquals(setOf("android.permission.CAMERA"), imported.bundle.surgeonConfig.removedPermissions)
        assertEquals(2, imported.restoredPayloadFiles)
        val restoredSoPath = imported.bundle.payloadConfig.extraSos.first().storedPath
        assertTrue(restoredSoPath.startsWith(extractDir.absolutePath))
        assertTrue(File(restoredSoPath).exists())

        // Zip-slip guard test
        val maliciousZip = tempFolder.newFile("evil.gpack")
        ZipOutputStream(FileOutputStream(maliciousZip)).use { z ->
            z.putNextEntry(ZipEntry("recipe.tsv"))
            z.write(engine.serializeMeta(top.wsdx233.gadgeter.patcher.GpackRecipeEngine.RecipeMeta(name = "Evil")).toByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry("../../escaped.txt"))
            z.write("pwn".toByteArray())
            z.closeEntry()
        }
        val evilImport = engine.importGpack(maliciousZip, tempFolder.newFolder("w2s4_evil"))
        assertEquals(1, evilImport.skippedUnsafeEntries)

        // Sequential batch queue with per-item failure isolation
        val queue = listOf(
            top.wsdx233.gadgeter.patcher.GpackRecipeEngine.BatchQueueItem("1", "app1.apk", "/tmp/1.apk"),
            top.wsdx233.gadgeter.patcher.GpackRecipeEngine.BatchQueueItem("2", "bad.apk", "/tmp/2.apk"),
            top.wsdx233.gadgeter.patcher.GpackRecipeEngine.BatchQueueItem("3", "app3.apk", "/tmp/3.apk")
        )
        val executionOrder = mutableListOf<String>()
        val summary = engine.runBatch(
            initialItems = queue,
            onUpdate = {},
            processor = { item, onProgress ->
                executionOrder.add(item.id)
                onProgress(0.5f, "Patching")
                if (item.id == "2") error("Corrupted DEX")
                top.wsdx233.gadgeter.patcher.GpackRecipeEngine.BatchOutcome(
                    success = true,
                    outputPath = "/out/${item.displayName}",
                    packageName = "com.test.app${item.id}",
                    summary = "Injected"
                )
            }
        )
        assertEquals(listOf("1", "2", "3"), executionOrder)
        assertEquals(2, summary.succeeded)
        assertEquals(1, summary.failed)
        assertEquals(0, summary.cancelled)
        val reportText = engine.formatReport(summary, "QA Debug Pack")
        assertTrue(reportText.contains("Corrupted DEX"))
        assertTrue(reportText.contains("app3.apk"))
    }

    @Test
    fun wave2Stage5_runtimeCompanionParsingCommandsAndRealTcpProbe() {
        val companion = top.wsdx233.gadgeter.patcher.RuntimeCompanionEngine

        // Listen mode parsing (0.0.0.0 normalized to 127.0.0.1 for desktop adb forward / local probe)
        val listenJson = """
            {
              "interaction": {
                "type": "listen",
                "address": "0.0.0.0",
                "port": 27123,
                "on_load": "wait"
              }
            }
        """.trimIndent()
        val listenEp = companion.parseEndpointFromJson(listenJson)
        assertEquals("listen", listenEp.interactionType)
        assertEquals("127.0.0.1", listenEp.host)
        assertEquals(27123, listenEp.port)
        assertEquals("wait", listenEp.onLoad)
        assertTrue(listenEp.isListenMode)

        val cmds = companion.buildCommands(listenEp, packageName = "com.demo.qa", scriptFileName = "ssl.js")
        val joined = companion.formatAllCommands(listenEp, packageName = "com.demo.qa", scriptFileName = "ssl.js")
        assertTrue(cmds.any { it.command == "adb forward tcp:27123 tcp:27123" })
        assertTrue(joined.contains("frida -H 127.0.0.1:27123 -n Gadget"))
        assertTrue(joined.contains("frida -H 127.0.0.1:27123 -n Gadget -l ssl.js"))
        assertTrue(joined.contains("objection -N -h 127.0.0.1 -p 27123 -g Gadget explore"))
        assertTrue(joined.contains("adb logcat -s Gadgeter:I Frida:I AndroidRuntime:E"))
        assertTrue(joined.contains("monkey -p com.demo.qa"))

        // Script & connect mode parsing
        val scriptEp = companion.parseEndpointFromJson("""{"interaction":{"type":"script","path":"./libhook.js.so"}}""")
        assertTrue(scriptEp.isScriptMode)
        assertEquals("./libhook.js.so", scriptEp.scriptPath)
        val connectEp = companion.parseEndpointFromJson("""{"interaction":{"type":"connect","address":"192.168.1.10","port":28000}}""")
        assertTrue(connectEp.isConnectMode)
        assertEquals("192.168.1.10", connectEp.host)
        assertTrue(companion.buildCommands(connectEp).any { it.command.contains("adb reverse tcp:28000 tcp:28000") })

        // Invalid port check
        val badProbe = companion.probeTcpPort("127.0.0.1", 99999)
        assertFalse(badProbe.reachable)
        assertTrue(badProbe.errorMessage.contains("Invalid port"))

        // Real ephemeral TCP ServerSocket probe (open -> reachable, closed -> unreachable)
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val ephemeralPort = server.localPort
        try {
            val openRes = companion.probeTcpPort("127.0.0.1", ephemeralPort, timeoutMs = 1500)
            assertTrue("Expected open port $ephemeralPort to be reachable: $openRes", openRes.reachable)
            assertTrue(openRes.latencyMillis >= 0L)
        } finally {
            server.close()
        }
        val closedRes = companion.probeTcpPort("127.0.0.1", ephemeralPort, timeoutMs = 800)
        assertFalse("Expected closed port $ephemeralPort to be unreachable", closedRes.reachable)
    }

    @Test
    fun turboStreaming_selectiveExtractStreamingAlignAndSingleClassSmali() {
        val turbo = top.wsdx233.gadgeter.patcher.TurboStreamingEngine

        // 1. Stale work dir cleanup
        val fakeCache = tempFolder.newFolder("turbo_cache")
        val stale = File(fakeCache, "work_111").apply { mkdirs(); File(this, "tmp").writeText("old") }
        val active = File(fakeCache, "work_222").apply { mkdirs() }
        assertEquals(1, turbo.cleanupStaleWorkDirs(fakeCache, activeWorkDirName = "work_222"))
        assertFalse(stale.exists())
        assertTrue(active.exists())

        // 2. Build a multi-class real DEX file (MyApp + UntouchedClass)
        val srcSmaliDir = tempFolder.newFolder("turbo_src_smali")
        File(srcSmaliDir, "com/demo").mkdirs()
        File(srcSmaliDir, "com/demo/MyApp.smali").writeText(
            """
            .class public Lcom/demo/MyApp;
            .super Landroid/app/Application;
            .method public constructor <init>()V
                .locals 0
                invoke-direct {p0}, Landroid/app/Application;-><init>()V
                return-void
            .end method
            """.trimIndent()
        )
        File(srcSmaliDir, "com/demo/Untouched.smali").writeText(
            """
            .class public Lcom/demo/Untouched;
            .super Ljava/lang/Object;
            .method public static answer()I
                .locals 1
                const/16 v0, 0x2a
                return v0
            .end method
            """.trimIndent()
        )
        val dexFile = tempFolder.newFile("turbo_classes.dex")
        top.wsdx233.gadgeter.patcher.GadgetInjector.reassembleDex(srcSmaliDir, dexFile, apiLevel = 26)

        // 3. Build a synthetic APK containing untouched big assets, libs, arsc, old signatures, and delete target
        val sourceApk = tempFolder.newFile("turbo_source.apk")
        val origSoBytes = buildSyntheticElf64(183, 16384L)
        val bigAssetBytes = ByteArray(65536) { (it % 251).toByte() }
        val arscBytes = ByteArray(1234) { 0x42 }
        ZipOutputStream(FileOutputStream(sourceApk)).use { z ->
            fun put(name: String, bytes: ByteArray) {
                z.putNextEntry(ZipEntry(name))
                z.write(bytes)
                z.closeEntry()
            }
            put("AndroidManifest.xml", buildSampleManifestAxml(false))
            put("classes.dex", dexFile.readBytes())
            put("resources.arsc", arscBytes)
            put("assets/big.pak", bigAssetBytes)
            put("assets/obsolete.txt", "delete-me".toByteArray())
            put("lib/arm64-v8a/liborig.so", origSoBytes)
            put("lib/x86_64/libdrop.so", origSoBytes)
            put("META-INF/MANIFEST.MF", "old-sig".toByteArray())
            put("META-INF/CERT.RSA", "old-rsa".toByteArray())
        }

        // 4. Selective extraction skips big.pak, liborig.so, libdrop.so, resources.arsc, META-INF
        val overlayDir = tempFolder.newFolder("turbo_overlay")
        val ws = turbo.extractSelectiveWorkspace(sourceApk, overlayDir)
        assertEquals(setOf("arm64-v8a", "x86_64"), ws.existingAbis)
        assertEquals(2, ws.extractedCount) // AndroidManifest.xml + classes.dex
        assertTrue(File(overlayDir, "AndroidManifest.xml").exists())
        assertTrue(File(overlayDir, "classes.dex").exists())
        assertFalse(File(overlayDir, "assets/big.pak").exists())
        assertFalse(File(overlayDir, "lib/arm64-v8a/liborig.so").exists())
        assertTrue(ws.skippedBytes >= bigAssetBytes.size.toLong())

        // 5. Targeted single-class Smali patch with safeWrapper=true
        val patchRes = top.wsdx233.gadgeter.patcher.GadgetInjector.patchSingleClassViaSmali(
            dexFile = File(overlayDir, "classes.dex"),
            workDir = tempFolder.newFolder("turbo_single_work"),
            targetClassName = "com.demo.MyApp",
            libName = "gadget-turbo",
            apiLevel = 26,
            safeWrapper = true
        )
        assertTrue("Targeted single-class patch failed: $patchRes", patchRes.success)
        val verifySmali = tempFolder.newFolder("turbo_verify_smali")
        top.wsdx233.gadgeter.patcher.GadgetInjector.disassembleDex(File(overlayDir, "classes.dex"), verifySmali, apiLevel = 26)
        val patchedApp = File(verifySmali, "com/demo/MyApp.smali").readText()
        assertTrue(patchedApp.contains("\"gadget-turbo\""))
        assertTrue(patchedApp.contains("Ljava/lang/UnsatisfiedLinkError;"))
        assertTrue(File(verifySmali, "com/demo/Untouched.smali").readText().contains("0x2a"))

        // Add new injected gadget .so to overlay
        File(overlayDir, "lib/arm64-v8a").mkdirs()
        File(overlayDir, "lib/arm64-v8a/libgadget.so").writeBytes(origSoBytes)

        // 6. Streaming repack with keepAbis + deleted entry
        val outApk = tempFolder.newFile("turbo_output.apk")
        val stats = turbo.repackStreaming(
            sourceApk = sourceApk,
            overlayDir = overlayDir,
            outputApk = outApk,
            keepAbis = setOf("arm64-v8a"),
            deletedEntryPaths = setOf("assets/obsolete.txt")
        )
        assertTrue(stats.copiedFromSourceCount >= 3) // big.pak, resources.arsc, liborig.so
        assertEquals(3, stats.replacedOrAddedCount)  // AndroidManifest.xml, classes.dex, libgadget.so
        assertEquals(4, stats.deletedOrStrippedCount) // MANIFEST.MF, CERT.RSA, obsolete.txt, libdrop.so

        // Verify output contents & byte-exact 4B/16KB alignment
        java.util.zip.ZipFile(outApk).use { zip ->
            assertNotNull(zip.getEntry("assets/big.pak"))
            assertNotNull(zip.getEntry("lib/arm64-v8a/liborig.so"))
            assertNotNull(zip.getEntry("lib/arm64-v8a/libgadget.so"))
            assertNull(zip.getEntry("lib/x86_64/libdrop.so"))
            assertNull(zip.getEntry("assets/obsolete.txt"))
            assertNull(zip.getEntry("META-INF/CERT.RSA"))
            assertEquals(bigAssetBytes.size.toLong(), zip.getInputStream(zip.getEntry("assets/big.pak")).readBytes().size.toLong())
        }

        // Parse Central Directory -> Local File Headers (exact same way zipalign/PackageManager verify alignment)
        val raw = outApk.readBytes()
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        var eocd = raw.size - 22
        while (eocd >= 0 && buf.getInt(eocd) != 0x06054B50) eocd--
        assertTrue("Missing ZIP EOCD", eocd >= 0)
        val cdCount = buf.getShort(eocd + 10).toInt() and 0xFFFF
        var cdOff = buf.getInt(eocd + 16)
        var checkedSo = 0
        var checkedArsc = 0
        repeat(cdCount) {
            assertEquals(0x02014B50, buf.getInt(cdOff))
            val method = buf.getShort(cdOff + 10).toInt() and 0xFFFF
            val nameLen = buf.getShort(cdOff + 28).toInt() and 0xFFFF
            val extraLen = buf.getShort(cdOff + 30).toInt() and 0xFFFF
            val commentLen = buf.getShort(cdOff + 32).toInt() and 0xFFFF
            val lfhOff = buf.getInt(cdOff + 42)
            val name = String(raw, cdOff + 46, nameLen, Charsets.UTF_8)
            val lfhNameLen = buf.getShort(lfhOff + 26).toInt() and 0xFFFF
            val lfhExtraLen = buf.getShort(lfhOff + 28).toInt() and 0xFFFF
            val dataStart = lfhOff + 30 + lfhNameLen + lfhExtraLen
            if (name.endsWith(".so") && method == 0) {
                assertEquals("16KB alignment failed for $name at offset $dataStart", 0, dataStart % 16384)
                checkedSo++
            }
            if (name == "resources.arsc" && method == 0) {
                assertEquals("4B alignment failed for resources.arsc at offset $dataStart", 0, dataStart % 4)
                checkedArsc++
            }
            cdOff += 46 + nameLen + extraLen + commentLen
        }
        assertEquals(2, checkedSo)
        assertEquals(1, checkedArsc)
    }

    @Test
    fun turboStreaming_multiSplitBundleZeroUnpackAndAlignment() {
        val dir = tempFolder.newFolder("gadgeter_split_turbo_test")
        try {
            val baseApk = File(dir, "base.apk")
            val split1 = File(dir, "split_feature.apk")
            val split2 = File(dir, "split_override.apk")
            val bundleApks = File(dir, "game.apks")

            fun writeApk(target: File, entries: List<Triple<String, ByteArray, Int>>) {
                ZipOutputStream(FileOutputStream(target)).use { zos ->
                    for ((name, bytes, method) in entries) {
                        val e = ZipEntry(name)
                        if (method == ZipEntry.STORED) {
                            e.method = ZipEntry.STORED
                            e.size = bytes.size.toLong()
                            e.compressedSize = bytes.size.toLong()
                            e.crc = java.util.zip.CRC32().apply { update(bytes) }.value
                        }
                        zos.putNextEntry(e)
                        zos.write(bytes)
                        zos.closeEntry()
                    }
                }
            }

            val baseManifest = "BASE_MANIFEST".toByteArray()
            val baseDex = "BASE_DEX".toByteArray()
            val baseArsc = "BASE_ARSC".toByteArray()
            val baseBigPak = ByteArray(1024) { 0x11 }
            val baseGameSo = ByteArray(4096) { 0x22 }
            writeApk(
                baseApk,
                listOf(
                    Triple("AndroidManifest.xml", baseManifest, ZipEntry.DEFLATED),
                    Triple("classes.dex", baseDex, ZipEntry.DEFLATED),
                    Triple("resources.arsc", baseArsc, ZipEntry.STORED),
                    Triple("assets/base_big.pak", baseBigPak, ZipEntry.DEFLATED),
                    Triple("lib/arm64-v8a/libgame.so", baseGameSo, ZipEntry.STORED),
                    Triple("META-INF/CERT.RSA", "OLD_SIG".toByteArray(), ZipEntry.DEFLATED)
                )
            )

            val split1Dex = "SPLIT1_DEX".toByteArray()
            val split1ExtraSo = ByteArray(2048) { 0x33 }
            val split1X86So = ByteArray(1024) { 0x44 }
            val split1Pak = "SPLIT1_PAK".toByteArray()
            writeApk(
                split1,
                listOf(
                    Triple("AndroidManifest.xml", "SPLIT_MANIFEST".toByteArray(), ZipEntry.DEFLATED),
                    Triple("classes.dex", split1Dex, ZipEntry.DEFLATED),
                    Triple("resources.arsc", "SPLIT_ARSC".toByteArray(), ZipEntry.STORED),
                    Triple("assets/split_pak.bin", split1Pak, ZipEntry.DEFLATED),
                    Triple("lib/arm64-v8a/libextra.so", split1ExtraSo, ZipEntry.STORED),
                    Triple("lib/x86_64/libx86.so", split1X86So, ZipEntry.STORED),
                    Triple("META-INF/SPLIT.SF", "OLD_SPLIT_SIG".toByteArray(), ZipEntry.DEFLATED),
                    Triple("stamp-cert-sha256", "STAMP".toByteArray(), ZipEntry.DEFLATED)
                )
            )

            val overrideGameSo = ByteArray(4096) { 0x55 }
            writeApk(
                split2,
                listOf(
                    Triple("assets/base_big.pak", ByteArray(1024) { 0x66 }, ZipEntry.DEFLATED),
                    Triple("lib/arm64-v8a/libgame.so", overrideGameSo, ZipEntry.STORED)
                )
            )

            // Pack into a .apks bundle archive and extract via extractBundleApks
            ZipOutputStream(FileOutputStream(bundleApks)).use { zos ->
                for (f in listOf(baseApk, split1, split2)) {
                    zos.putNextEntry(ZipEntry(f.name))
                    f.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
            val bundleDir = File(dir, "bundle_out")
            val extractedBundle = top.wsdx233.gadgeter.patcher.SplitApkMerger.extractBundleApks(bundleApks, bundleDir) {}
            assertEquals("apks", extractedBundle.bundleType)
            assertEquals("base.apk", extractedBundle.baseApkFile.name)
            assertEquals(2, extractedBundle.splitApks.size)

            val overlayDir = File(dir, "overlay")
            val orderedSplits = extractedBundle.splitApks.sortedBy { it.name }
            val multiStats = top.wsdx233.gadgeter.patcher.TurboStreamingEngine.extractSelectiveMultiWorkspace(
                baseApk = extractedBundle.baseApkFile,
                splitApks = orderedSplits,
                overlayDir = overlayDir,
                options = top.wsdx233.gadgeter.patcher.TurboStreamingEngine.SelectiveOptions()
            )
            assertEquals(1, multiStats.mergedDexCount)
            assertEquals(3, multiStats.mergedLibCount)
            assertEquals(setOf("arm64-v8a", "x86_64"), multiStats.existingAbis)
            assertTrue(multiStats.skippedConflicts.any { it.contains("resources.arsc") })
            assertTrue(multiStats.skippedConflicts.any { it.contains("assets/base_big.pak") })
            assertTrue(File(overlayDir, "AndroidManifest.xml").exists())
            assertTrue(File(overlayDir, "classes.dex").exists())
            assertTrue(File(overlayDir, "classes2.dex").exists())
            org.junit.Assert.assertArrayEquals(split1Dex, File(overlayDir, "classes2.dex").readBytes())
            // Heavy untouched files MUST NOT have been extracted to disk
            assertFalse(File(overlayDir, "assets/base_big.pak").exists())
            assertFalse(File(overlayDir, "assets/split_pak.bin").exists())
            assertFalse(File(overlayDir, "lib/arm64-v8a/libgame.so").exists())
            assertFalse(File(overlayDir, "lib/arm64-v8a/libextra.so").exists())

            val outputApk = File(dir, "merged_out.apk")
            val repackStats = top.wsdx233.gadgeter.patcher.TurboStreamingEngine.repackMultiStreaming(
                baseApk = extractedBundle.baseApkFile,
                splitApks = orderedSplits,
                overlayDir = overlayDir,
                outputApk = outputApk,
                keepAbis = setOf("arm64-v8a")
            )
            assertTrue(repackStats.copiedFromSourceCount > 0)
            assertEquals(3, repackStats.replacedOrAddedCount) // manifest + classes.dex + classes2.dex

            // Verify zero duplicate entries & exact source-winner content
            val seen = HashSet<String>()
            java.util.zip.ZipFile(outputApk).use { z ->
                val entries = z.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    assertTrue("Duplicate ZIP entry: ${e.name}", seen.add(e.name))
                }
                org.junit.Assert.assertArrayEquals(baseManifest, z.getInputStream(z.getEntry("AndroidManifest.xml")).readBytes())
                org.junit.Assert.assertArrayEquals(baseArsc, z.getInputStream(z.getEntry("resources.arsc")).readBytes())
                org.junit.Assert.assertArrayEquals(baseBigPak, z.getInputStream(z.getEntry("assets/base_big.pak")).readBytes())
                org.junit.Assert.assertArrayEquals(split1Pak, z.getInputStream(z.getEntry("assets/split_pak.bin")).readBytes())
                org.junit.Assert.assertArrayEquals(split1Dex, z.getInputStream(z.getEntry("classes2.dex")).readBytes())
                org.junit.Assert.assertArrayEquals(overrideGameSo, z.getInputStream(z.getEntry("lib/arm64-v8a/libgame.so")).readBytes())
                org.junit.Assert.assertArrayEquals(split1ExtraSo, z.getInputStream(z.getEntry("lib/arm64-v8a/libextra.so")).readBytes())
                assertNull(z.getEntry("lib/x86_64/libx86.so"))
                assertNull(z.getEntry("META-INF/CERT.RSA"))
                assertNull(z.getEntry("META-INF/SPLIT.SF"))
                assertNull(z.getEntry("stamp-cert-sha256"))
            }

            // Verify 16KB .so alignment and 4B resources.arsc alignment via Central Directory
            val raw = outputApk.readBytes()
            val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            var eocd = raw.size - 22
            while (eocd >= 0 && buf.getInt(eocd) != 0x06054B50) eocd--
            assertTrue("EOCD not found", eocd >= 0)
            val totalEntries = buf.getShort(eocd + 10).toInt() and 0xFFFF
            var cdOff = buf.getInt(eocd + 16)
            var checkedSo = 0
            var checkedArsc = 0
            repeat(totalEntries) {
                assertEquals(0x02014B50, buf.getInt(cdOff))
                val method = buf.getShort(cdOff + 10).toInt() and 0xFFFF
                val nameLen = buf.getShort(cdOff + 28).toInt() and 0xFFFF
                val extraLen = buf.getShort(cdOff + 30).toInt() and 0xFFFF
                val commentLen = buf.getShort(cdOff + 32).toInt() and 0xFFFF
                val lfhOff = buf.getInt(cdOff + 42)
                val name = String(raw, cdOff + 46, nameLen, Charsets.UTF_8)
                val lfhNameLen = buf.getShort(lfhOff + 26).toInt() and 0xFFFF
                val lfhExtraLen = buf.getShort(lfhOff + 28).toInt() and 0xFFFF
                val dataStart = lfhOff + 30 + lfhNameLen + lfhExtraLen
                if (name.endsWith(".so") && method == 0) {
                    assertEquals("16KB alignment failed for $name at offset $dataStart", 0, dataStart % 16384)
                    checkedSo++
                }
                if (name == "resources.arsc" && method == 0) {
                    assertEquals("4B alignment failed for resources.arsc at offset $dataStart", 0, dataStart % 4)
                    checkedArsc++
                }
                cdOff += 46 + nameLen + extraLen + commentLen
            }
            assertEquals(2, checkedSo)
            assertEquals(1, checkedArsc)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun buildSurgeonTestManifestAxml(): ByteArray {
        val ns = "http://schemas.android.com/apk/res/android"
        val strings = listOf(
            ns,                                 // 0
            "name",                             // 1
            "exported",                         // 2
            "scheme",                           // 3
            "minSdkVersion",                    // 4
            "targetSdkVersion",                 // 5
            "allowBackup",                      // 6
            "usesCleartextTraffic",             // 7
            "manifest",                         // 8
            "package",                          // 9
            "com.demo.app",                     // 10
            "uses-sdk",                         // 11
            "uses-permission",                  // 12
            "android.permission.CAMERA",        // 13
            "android.permission.INTERNET",      // 14
            "application",                      // 15
            "activity",                         // 16
            ".MainActivity",                    // 17
            "intent-filter",                    // 18
            "data",                             // 19
            "demo",                             // 20
            "service",                          // 21
            ".SecretService"                    // 22
        )
        val resIds = intArrayOf(
            0,
            AxmlPatcher.RES_ID_NAME,
            AxmlPatcher.RES_ID_EXPORTED,
            AxmlPatcher.RES_ID_SCHEME,
            AxmlPatcher.RES_ID_MIN_SDK_VERSION,
            AxmlPatcher.RES_ID_TARGET_SDK_VERSION,
            AxmlPatcher.RES_ID_ALLOW_BACKUP,
            AxmlPatcher.RES_ID_USES_CLEARTEXT_TRAFFIC
        )
        val pool = buildPool(strings)
        val resMap = buildResMap(resIds)
        val body = ByteArrayOutputStream().apply {
            write(startElem(8, listOf(Attr(-1, 9, 10, 0x03, 10))))
            write(startElem(11, listOf(
                Attr(0, 4, -1, 0x10, 21),
                Attr(0, 5, -1, 0x10, 33)
            )))
            write(endElem(11))
            write(startElem(12, listOf(Attr(0, 1, 13, 0x03, 13))))
            write(endElem(12))
            write(startElem(12, listOf(Attr(0, 1, 14, 0x03, 14))))
            write(endElem(12))
            write(startElem(15, listOf(
                Attr(0, 6, -1, 0x12, -1),
                Attr(0, 7, -1, 0x12, 0)
            )))
            write(startElem(16, listOf(
                Attr(0, 1, 17, 0x03, 17),
                Attr(0, 2, -1, 0x12, 0)
            )))
            write(startElem(18, emptyList()))
            write(startElem(19, listOf(Attr(0, 3, 20, 0x03, 20))))
            write(endElem(19))
            write(endElem(18))
            write(endElem(16))
            write(startElem(21, listOf(Attr(0, 1, 22, 0x03, 22))))
            write(endElem(21))
            write(endElem(15))
            write(endElem(8))
        }.toByteArray()

        val total = 8 + pool.size + resMap.size + body.size
        return ByteArrayOutputStream(total).apply {
            val h = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            h.putShort(0x0003); h.putShort(8); h.putInt(total)
            write(h.array()); write(pool); write(resMap); write(body)
        }.toByteArray()
    }

    private fun buildDeepCloneTestManifestAxml(): ByteArray {
        val ns = "http://schemas.android.com/apk/res/android"
        val strings = listOf(
            ns,                                 // 0
            "label",                            // 1
            "icon",                             // 2
            "name",                             // 3
            "sharedUserId",                     // 4
            "process",                          // 5
            "taskAffinity",                     // 6
            "versionCode",                      // 7
            "versionName",                      // 8
            "manifest",                         // 9
            "package",                          // 10
            "com.demo.app",                     // 11
            "android.uid.system",               // 12
            "1.0.0",                            // 13
            "application",                      // 14
            ".MyApp",                           // 15
            "Original Demo",                    // 16
            "activity",                         // 17
            ".MainActivity",                    // 18
            "service",                          // 19
            ".SyncService",                     // 20
            "com.demo.global",                  // 21
            ":remote"                           // 22
        )
        val resIds = intArrayOf(
            0,
            AxmlPatcher.RES_ID_LABEL,
            AxmlPatcher.RES_ID_ICON,
            AxmlPatcher.RES_ID_NAME,
            AxmlPatcher.RES_ID_SHARED_USER_ID,
            AxmlPatcher.RES_ID_PROCESS,
            AxmlPatcher.RES_ID_TASK_AFFINITY,
            AxmlPatcher.RES_ID_VERSION_CODE,
            AxmlPatcher.RES_ID_VERSION_NAME
        )
        val pool = buildPool(strings)
        val resMap = buildResMap(resIds)
        val body = ByteArrayOutputStream().apply {
            write(startElem(9, listOf(
                Attr(-1, 10, 11, 0x03, 11),
                Attr(0, 4, 12, 0x03, 12),
                Attr(0, 7, -1, 0x10, 10),
                Attr(0, 8, 13, 0x03, 13)
            )))
            write(startElem(14, listOf(
                Attr(0, 3, 15, 0x03, 15),
                Attr(0, 1, 16, 0x03, 16),
                Attr(0, 2, -1, 0x01, 0x7F010000)
            )))
            write(startElem(17, listOf(
                Attr(0, 3, 18, 0x03, 18),
                Attr(0, 6, 11, 0x03, 11),
                Attr(0, 5, 21, 0x03, 21)
            )))
            write(endElem(17))
            write(startElem(19, listOf(
                Attr(0, 3, 20, 0x03, 20),
                Attr(0, 5, 22, 0x03, 22)
            )))
            write(endElem(19))
            write(endElem(14))
            write(endElem(9))
        }.toByteArray()

        val total = 8 + pool.size + resMap.size + body.size
        return ByteArrayOutputStream(total).apply {
            val h = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            h.putShort(0x0003); h.putShort(8); h.putInt(total)
            write(h.array()); write(pool); write(resMap); write(body)
        }.toByteArray()
    }

    private fun buildSyntheticElf64(machine: Int, ptLoadAlign: Long): ByteArray {
        val buf = ByteBuffer.allocate(64 + 56).order(ByteOrder.LITTLE_ENDIAN)
        // ELF magic + class=2 (64-bit) + data=1 (LE) + version=1
        buf.put(0x7F.toByte()); buf.put('E'.code.toByte()); buf.put('L'.code.toByte()); buf.put('F'.code.toByte())
        buf.put(2.toByte()); buf.put(1.toByte()); buf.put(1.toByte())
        buf.position(16); buf.putShort(3) // ET_DYN
        buf.putShort(machine.toShort())   // e_machine
        buf.putInt(1)                     // e_version
        buf.position(32); buf.putLong(64L)// e_phoff = 64
        buf.position(52); buf.putShort(64)// e_ehsize
        buf.putShort(56)                  // e_phentsize
        buf.putShort(1)                   // e_phnum = 1
        // Program header (PT_LOAD) at offset 64
        buf.position(64)
        buf.putInt(1)                     // p_type = PT_LOAD
        buf.putInt(5)                     // p_flags = PF_R | PF_X
        buf.position(64 + 48)
        buf.putLong(ptLoadAlign)          // p_align
        return buf.array()
    }

    // --- Helpers ---
    private fun translateAxml(bytes: ByteArray): String {
        val translator = XmlTranslator()
        val parser = BinaryXmlParser(ByteBuffer.wrap(bytes), ResourceTable())
        parser.xmlStreamer = translator
        parser.parse()
        return translator.xml
    }

    private fun createTestPkcs12(outFile: File, password: String, alias: String) {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }
        val kp = kpg.generateKeyPair()
        val issuer = X500Name("CN=TestUser")
        val now = System.currentTimeMillis()
        val certBuilder = JcaX509v3CertificateBuilder(
            issuer, BigInteger.valueOf(now),
            Date(now - 86_400_000L), Date(now + 86_400_000L * 365L),
            issuer, kp.public
        )
        val signer = JcaContentSignerBuilder("SHA256WithRSAEncryption").build(kp.private)
        val cert = JcaX509CertificateConverter().getCertificate(certBuilder.build(signer))
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry(alias, kp.private, password.toCharArray(), arrayOf(cert))
        FileOutputStream(outFile).use { ks.store(it, password.toCharArray()) }
    }

    private fun buildSampleManifestAxml(includeSplitFlags: Boolean): ByteArray {
        val ns = "http://schemas.android.com/apk/res/android"
        val strings = mutableListOf(
            ns,                                                      // 0
            "name",                                                  // 1
            "value",                                                 // 2
            "authorities",                                           // 3
            "isSplitRequired",                                       // 4
            "requiredSplitTypes",                                    // 5
            "splitTypes",                                            // 6
            "manifest",                                              // 7
            "package",                                               // 8
            "com.demo.app",                                          // 9
            "permission",                                            // 10
            "uses-permission",                                       // 11
            "com.demo.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION", // 12
            "android.permission.INTERNET",                           // 13
            "application",                                           // 14
            ".MyApp",                                                // 15
            "activity",                                              // 16
            ".MainActivity",                                         // 17
            "provider",                                              // 18
            ".InitProvider",                                         // 19
            "com.demo.app.fileprovider;custom.authority",            // 20
            "meta-data",                                             // 21
            "com.android.vending.splits.required",                   // 22
            "base__abi"                                              // 23
        )
        val resIds = intArrayOf(
            0,
            AxmlPatcher.RES_ID_NAME,
            AxmlPatcher.RES_ID_VALUE,
            AxmlPatcher.RES_ID_AUTHORITIES,
            AxmlPatcher.RES_ID_IS_SPLIT_REQUIRED,
            AxmlPatcher.RES_ID_REQUIRED_SPLIT_TYPES,
            AxmlPatcher.RES_ID_SPLIT_TYPES
        )

        val pool = buildPool(strings)
        val resMap = buildResMap(resIds)
        val body = ByteArrayOutputStream().apply {
            val manifestAttrs = mutableListOf(Attr(-1, 8, 9, 0x03, 9))
            if (includeSplitFlags) {
                manifestAttrs.add(Attr(0, 5, 23, 0x03, 23))
                manifestAttrs.add(Attr(0, 6, 23, 0x03, 23))
            }
            write(startElem(7, manifestAttrs))

            write(startElem(10, listOf(Attr(0, 1, 12, 0x03, 12))))
            write(endElem(10))
            write(startElem(11, listOf(Attr(0, 1, 12, 0x03, 12))))
            write(endElem(11))
            write(startElem(11, listOf(Attr(0, 1, 13, 0x03, 13))))
            write(endElem(11))

            val appAttrs = mutableListOf(Attr(0, 1, 15, 0x03, 15))
            if (includeSplitFlags) {
                appAttrs.add(Attr(0, 4, -1, 0x12, -1))
            }
            write(startElem(14, appAttrs))
            write(startElem(16, listOf(Attr(0, 1, 17, 0x03, 17))))
            write(endElem(16))
            write(startElem(18, listOf(Attr(0, 1, 19, 0x03, 19), Attr(0, 3, 20, 0x03, 20))))
            write(endElem(18))
            if (includeSplitFlags) {
                write(startElem(21, listOf(Attr(0, 1, 22, 0x03, 22), Attr(0, 2, -1, 0x12, -1))))
                write(endElem(21))
            }
            write(endElem(14))
            write(endElem(7))
        }.toByteArray()

        val total = 8 + pool.size + resMap.size + body.size
        return ByteArrayOutputStream(total).apply {
            val h = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            h.putShort(0x0003)
            h.putShort(8)
            h.putInt(total)
            write(h.array())
            write(pool)
            write(resMap)
            write(body)
        }.toByteArray()
    }

    private fun buildSampleArsc(includeExistingXmlType: Boolean): ByteArray {
        val globalPool = buildPool(listOf("res/xml/existing.xml"))
        val typePool = buildPool(if (includeExistingXmlType) listOf("xml") else listOf("string"))
        val keyPool = buildPool(listOf("existing_item"))

        val pkgBody = ByteArrayOutputStream().apply {
            write(typePool)
            write(keyPool)
            // typeSpec for typeId=1
            write(ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0202); putShort(16); putInt(20)
                put(1.toByte()); put(0.toByte()); putShort(0)
                putInt(1); putInt(0)
            }.array())
            if (includeExistingXmlType) {
                // First put a qualified config (sdkVersion = 22) so we verify default-config preference
                write(buildTypeChunk(typeId = 1, keyIdx = 0, strIdx = 0, sdkVersion = 22))
            }
            // Default all-zero config
            write(buildTypeChunk(typeId = 1, keyIdx = 0, strIdx = 0, sdkVersion = 0))
        }.toByteArray()

        val pkgHeaderSize = 288
        val pkgSize = pkgHeaderSize + pkgBody.size
        val pkgHeader = ByteBuffer.allocate(pkgHeaderSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0200); putShort(pkgHeaderSize.toShort()); putInt(pkgSize)
            putInt(0x7F) // id
            // 256 bytes UTF-16LE name
            val nameBytes = "com.demo.app".toByteArray(Charsets.UTF_16LE)
            position(12); put(nameBytes)
            position(268); putInt(pkgHeaderSize) // typeStrings
            putInt(1) // lastPublicType
            putInt(pkgHeaderSize + typePool.size) // keyStrings
            putInt(1) // lastPublicKey
            putInt(0) // typeIdOffset
        }.array()

        val total = 12 + globalPool.size + pkgSize
        return ByteArrayOutputStream(total).apply {
            write(ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0002); putShort(12); putInt(total); putInt(1)
            }.array())
            write(globalPool)
            write(pkgHeader)
            write(pkgBody)
        }.toByteArray()
    }

    private fun buildTypeChunk(typeId: Int, keyIdx: Int, strIdx: Int, sdkVersion: Int): ByteArray {
        val cfgSize = 64
        val headerSize = 20 + cfgSize
        val entriesStart = headerSize + 4
        val chunkSize = entriesStart + 16
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0201); putShort(headerSize.toShort()); putInt(chunkSize)
            put(typeId.toByte()); put(0.toByte()); putShort(0)
            putInt(1); putInt(entriesStart)
            putInt(cfgSize) // config.size at 20
            if (sdkVersion > 0) {
                position(20 + 28) // ResTable_config.sdkVersion offset
                putShort(sdkVersion.toShort())
            }
            position(headerSize)
            putInt(0) // entry offset 0
            putShort(8); putShort(0); putInt(keyIdx)
            putShort(8); put(0.toByte()); put(0x03.toByte()); putInt(strIdx)
        }.array()
    }

    private data class Attr(val ns: Int, val name: Int, val raw: Int, val type: Int, val data: Int)

    private fun startElem(nameIdx: Int, attrs: List<Attr>): ByteArray {
        val size = 36 + attrs.size * 20
        val b = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0x0102); b.putShort(16); b.putInt(size)
        b.putInt(1); b.putInt(-1); b.putInt(-1); b.putInt(nameIdx)
        b.putShort(20); b.putShort(20); b.putShort(attrs.size.toShort())
        b.putShort(0); b.putShort(0); b.putShort(0)
        for (a in attrs) {
            b.putInt(a.ns); b.putInt(a.name); b.putInt(a.raw)
            b.putShort(8); b.put(0.toByte()); b.put(a.type.toByte()); b.putInt(a.data)
        }
        return b.array()
    }

    private fun endElem(nameIdx: Int): ByteArray =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0103); putShort(16); putInt(24)
            putInt(1); putInt(-1); putInt(-1); putInt(nameIdx)
        }.array()

    private fun buildResMap(ids: IntArray): ByteArray {
        val size = 8 + ids.size * 4
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0180); putShort(8); putInt(size)
            ids.forEach { putInt(it) }
        }.array()
    }

    private fun buildPool(strings: List<String>): ByteArray {
        val offsets = IntArray(strings.size)
        val raw = ByteArrayOutputStream()
        for ((i, s) in strings.withIndex()) {
            offsets[i] = raw.size()
            val u16 = s.toByteArray(Charsets.UTF_16LE)
            raw.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(s.length.toShort()).array())
            raw.write(u16); raw.write(0); raw.write(0)
        }
        while (raw.size() % 4 != 0) raw.write(0)
        val dataBytes = raw.toByteArray()
        val start = 28 + strings.size * 4
        val size = start + dataBytes.size
        return ByteArrayOutputStream(size).apply {
            write(ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0001); putShort(28); putInt(size)
                putInt(strings.size); putInt(0); putInt(0); putInt(start); putInt(0)
            }.array())
            offsets.forEach { write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(it).array()) }
            write(dataBytes)
        }.toByteArray()
    }
}
