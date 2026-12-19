package org.sanket.tools

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import java.awt.Color
import java.awt.GraphicsEnvironment
import java.awt.image.BufferedImage
import javax.swing.ImageIcon
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.SwingUtilities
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
 *     ./gradlew -q :tools:run --args="coordinator"           (shows the code in a window)
 *     ./gradlew -q :tools:run --args="coordinator --text"    (in the terminal instead)
 */
fun main(args: Array<String>) {
    val options = args.drop(1).chunked(2).associate { it[0] to it.getOrNull(1) }
    val root = options["--root"]?.let(Path::of) ?: defaultRoot
    when (args.firstOrNull()) {
        "new-root" -> newRoot(root)
        "coordinator" -> coordinator(root, options["--days"]?.toIntOrNull() ?: 30, "--text" in args)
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
private fun coordinator(rootFile: Path, days: Int, asText: Boolean) {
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
    if (asText || GraphicsEnvironment.isHeadless()) {
        println(terminalQr(text))
        println("Clear the terminal afterwards (Cmd + K).")
    } else {
        // A window, not text: text in a terminal can leave gaps between lines that stop a camera reading it.
        // Nothing is written to disk; closing the window ends the program.
        println("A window with the code has opened. Close it once the phone has scanned it.")
        windowQr(text)
    }
}

/** Shows the code large, black on white, in a window that is the only copy of it. */
private fun windowQr(text: String) {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 4)
    val matrix: BitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    val scale = maxOf(4, 640 / matrix.width)
    val image = BufferedImage(matrix.width * scale, matrix.height * scale, BufferedImage.TYPE_BYTE_BINARY)
    for (y in 0 until image.height) for (x in 0 until image.width) {
        image.setRGB(x, y, if (matrix[x / scale, y / scale]) 0x000000 else 0xFFFFFF)
    }
    SwingUtilities.invokeLater {
        JFrame("Sanket coordinator setup: close after scanning").apply {
            defaultCloseOperation = JFrame.EXIT_ON_CLOSE
            contentPane.background = Color.WHITE
            add(JLabel(ImageIcon(image)))
            pack()
            setLocationRelativeTo(null)
            isVisible = true
            toFront()
        }
    }
}

/** Two rows of the code in each line of text, dark on light, so it scans in dark or light terminals. */
private fun terminalQr(text: String): String {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 2)
    val matrix: BitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
    return buildString {
        for (y in 0 until matrix.height step 2) {
            append("\u001b[30;47m")
            for (x in 0 until matrix.width) {
                val top = matrix[x, y]
                val bottom = y + 1 < matrix.height && matrix[x, y + 1]
                append(
                    when {
                        top && bottom -> '█'
                        top -> '▀'
                        bottom -> '▄'
                        else -> ' '
                    },
                )
            }
            append("\u001b[0m\n")
        }
    }
}

private fun fail(message: String): Nothing {
    System.err.println(message)
    exitProcess(1)
}
