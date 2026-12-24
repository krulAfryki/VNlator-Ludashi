import com.winlator.cmod.testlab.TextReader
import java.io.File

/** The text reader of the lab: the app's OcrReader when it is compiled in and TESTLAB_MODELS names its models. */
object LabReader {
    fun create(): TextReader? {
        val models = System.getenv("TESTLAB_MODELS") ?: return null
        return try {
            Class.forName("com.winlator.cmod.testlab.OcrReader").getConstructor(File::class.java).newInstance(File(models)) as TextReader
        } catch (e: ClassNotFoundException) {
            System.err.println("no OcrReader in this build")
            null
        }
    }
}
