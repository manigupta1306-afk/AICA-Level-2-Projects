package in.capdfpro.mobile;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.net.Uri;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.rendering.PDFRenderer;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.BufferedWriter;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;

final class PdfTools {
    private final ContentResolver resolver;
    private final File cache;

    PdfTools(ContentResolver resolver, File cache) {
        this.resolver = resolver;
        this.cache = cache;
    }

    private MemoryUsageSetting memory() {
        return MemoryUsageSetting.setupMixed(12L * 1024 * 1024).setTempDir(cache);
    }

    private PDDocument open(Uri source) throws IOException {
        try (InputStream stream = resolver.openInputStream(source)) {
            if (stream == null) throw new IOException("The file provider could not open the PDF.");
            return PDDocument.load(stream, "", memory());
        }
    }

    Preview preview(Uri source, int index) throws IOException {
        try (PDDocument pdf = open(source)) {
            int count = pdf.getNumberOfPages();
            if (index < 0 || index >= count) throw new IOException("Page is outside the PDF.");
            PDPage page = pdf.getPage(index);
            float dimension = Math.max(page.getCropBox().getWidth(), page.getCropBox().getHeight());
            float scale = Math.min(2f, 1500f / Math.max(1f, dimension));
            return new Preview(new PDFRenderer(pdf).renderImage(index, scale), count);
        }
    }

    void organise(Uri source, String selection, int rotation, File output) throws IOException {
        try (PDDocument pdf = open(source); PDDocument result = new PDDocument(memory())) {
            checkEditable(pdf);
            if (pdf.getDocumentCatalog().getAcroForm() != null) {
                throw new IOException("Page extraction and reordering require a PDF without form fields.");
            }
            for (int index : PageRange.parse(selection, pdf.getNumberOfPages())) {
                PDPage original = pdf.getPage(index);
                PDPage page = result.importPage(original);
                page.setResources(original.getResources());
                page.setRotation((page.getRotation() + rotation + 360) % 360);
            }
            result.save(output);
        }
    }

    void merge(List<Uri> sources, File output) throws IOException {
        PDFMergerUtility merger = new PDFMergerUtility();
        try (PDDocument result = new PDDocument(memory())) {
            for (Uri source : sources) {
                try (PDDocument pdf = open(source)) {
                    checkEditable(pdf);
                    merger.appendDocument(result, pdf);
                }
            }
            result.save(output);
        }
    }

    void text(Uri source, String selection, File output) throws IOException {
        try (PDDocument pdf = open(source);
             BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                     new FileOutputStream(output), StandardCharsets.UTF_8))) {
            if (!pdf.getCurrentAccessPermission().canExtractContent()) {
                throw new IOException("This PDF restricts text extraction.");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            for (int page : PageRange.parse(selection, pdf.getNumberOfPages())) {
                stripper.setStartPage(page + 1);
                stripper.setEndPage(page + 1);
                stripper.writeText(pdf, writer);
                writer.newLine();
            }
        }
    }

    void save(File source, Uri target) throws IOException {
        try (OutputStream stream = resolver.openOutputStream(target, "wt")) {
            if (stream == null) throw new IOException("The file provider could not save the result.");
            try (InputStream input = new java.io.FileInputStream(source)) {
                byte[] buffer = new byte[65536];
                for (int read; (read = input.read(buffer)) != -1;) stream.write(buffer, 0, read);
            }
        }
    }

    private void checkEditable(PDDocument pdf) throws IOException {
        if (pdf.isEncrypted() || !pdf.getSignatureDictionaries().isEmpty()) {
            throw new IOException("Choose an unsigned, unencrypted PDF for page changes.");
        }
    }

    record Preview(Bitmap bitmap, int pageCount) {}
}
