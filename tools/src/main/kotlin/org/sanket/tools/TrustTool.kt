package org.sanket.tools

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.sanket.core.protocol.ResponderKeys
import org.sanket.core.protocol.minutesSinceEpoch
import org.sanket.core.trust.CoordinatorPass
import org.sanket.core.trust.CoordinatorSetup
import org.sanket.core.trust.QrText
import org.sanket.core.trust.TrustRoot
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.time.Instant
import java.util.HexFormat
import kotlin.system.exitProcess

private val defaultRoot: Path = Path.of(System.getProperty("user.home"), ".sanket", "root.key")
private val hex = HexFormat.of()

/**
 * The organisation's side of enrolment. Usage, from the repository folder:
 *
 *     ./gradlew -q :tools:run --args="new-root"
 *     ./gradlew -q :tools:run --args="coordinator"
 */
fun main(args: Array<String>) {
    val options = args.drop(1).chunked(2).associate { it[0] to it.getOrNull(1) }
    val root = options["--root"]?.let(Path::of) ?: defaultRoot
    when (args.firstOrNull()) {
        "new-root" -> newRoot(root)
        "coordinator" -> coordinator(root, options["--days"]?.toIntOrNull() ?: 30)
        else -> fail("Use new-root or coordinator. Add --root <file> to use another key file.")
    }
}

/** Makes the root key once. Its public half goes into TrustRoot.kt, and the app is rebuilt. */
private fun newRoot(file: Path) {
    if (Files.exists(file)) fail("$file already exists. Refusing to replace it: every coordinator pass depends on it.")
    val seed = ByteArray(32).also(SecureRandom()::nextBytes)
    Files.createDirectories(file.parent, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    Files.writeString(file, hex.formatHex(seed) + "\n")
    println("Root key saved to $file. Keep a backup somewhere safe. Never put it in Git.")
    println("Root public key, for core/src/main/kotlin/org/sanket/core/trust/TrustRoot.kt:")
    println(hex.formatHex(ResponderKeys.publicKey(seed)))
}

/** Makes a new coordinator key and pass, and shows them once as a QR code for the coordinator's phone. */
private fun coordinator(rootFile: Path, days: Int) {
    if (!Files.exists(rootFile)) fail("No root key at $rootFile. Run new-root first.")
    val rootSeed = hex.parseHex(Files.readString(rootFile).trim())
    if (!ResponderKeys.publicKey(rootSeed).contentEquals(TrustRoot.PUBLIC_KEY)) {
        fail("This root key does not match TrustRoot.kt, so the app would refuse the pass.")
    }
    val seed = ByteArray(32).also(SecureRandom()::nextBytes)
    val validUntil = minutesSinceEpoch(Instant.now()) + days * 24 * 60
    val pass = CoordinatorPass.issue(rootSeed, ResponderKeys.publicKey(seed), validUntil)
    val text = QrText.encode(CoordinatorSetup(seed, pass).encode())
    println()
    println("On the coordinator's phone: Sanket > Setup > Set up as coordinator, then scan this code.")
    println("This code holds a private key. Do not photograph or screenshot it.")
    println("The pass lasts $days " + if (days == 1) "day." else "days.")
    println("If the code does not fit, make the window bigger or press Cmd + minus, then run this again.")
    println(terminalQr(text))
    println("Clear the terminal afterwards (Cmd + K), then close the window.")
}

/**
 * Each module is two spaces painted with a background colour: one line tall, two columns wide, so square.
 * Background colour fills the whole cell, so there are no gaps between lines for the camera to trip on
 * (block characters left gaps, and a real phone could not read them on 19 December).
 */
private fun terminalQr(text: String): String {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 4)
    val matrix: BitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    val dark = "\u001b[40m  "
    val light = "\u001b[107m  "
    return buildString {
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) append(if (matrix[x, y]) dark else light)
            append("\u001b[0m\n")
        }
    }
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
