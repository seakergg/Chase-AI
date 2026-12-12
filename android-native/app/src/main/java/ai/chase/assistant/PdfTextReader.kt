package ai.chase.assistant

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper

object PdfTextReader {
    fun extract(context: Context, uri: Uri): String {
        PDFBoxResourceLoader.init(context.applicationContext)
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("A PDF-fájl nem nyitható meg.")
        input.use { stream ->
            PDDocument.load(stream).use { document ->
                require(!document.isEncrypted) { "A jelszóval védett PDF jelenleg nem olvasható." }
                val stripper = PDFTextStripper()
                stripper.sortByPosition = true
                val output = StringBuilder()
                for (page in 1..document.numberOfPages) {
                    stripper.startPage = page
                    stripper.endPage = page
                    output.append(stripper.getText(document)).append('\n')
                    require(output.length <= 1_000_000) { "A PDF túl nagy a felolvasáshoz (max. 1 millió karakter)." }
                }
                return output.toString()
            }
        }
    }
}
