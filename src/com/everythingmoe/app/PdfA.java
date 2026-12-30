package com.everythingmoe.app;

import android.content.Context;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation;
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata;
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDOutputIntent;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Calendar;

/**
 * Adds the archive markers of PDF/A-2b (ISO 19005-2) to a clean picture PDF:
 * PDF 1.7 header, matching Info and XMP metadata with pdfaid part 2 conformance B,
 * and an sRGB ICC output intent. The source is already flattened images, so no
 * fonts, scripts, forms or encryption need to be considered. This does not run a
 * full PDF/A validator; it writes the structural pieces a validator checks first.
 */
final class PdfA {

    private static final String ICC_ASSET = "sRGB-v2-micro.icc";

    private PdfA() {
    }

    static byte[] archive(Context context, byte[] flat, String title) throws Exception {
        byte[] icc = readIcc(context);
        String safeTitle = title == null ? "" : title;
        PDDocument doc = PDDocument.load(flat);
        try {
            doc.getDocument().setVersion(1.7f);
            PDDocumentInformation info = doc.getDocumentInformation();
            info.setTitle(safeTitle);
            info.setCreator("EverythingMoe");
            info.setProducer("EverythingMoe archive copy (PDF/A-2b)");
            info.setCreationDate(Calendar.getInstance());
            info.setModificationDate(Calendar.getInstance());
            PDMetadata metadata = new PDMetadata(doc);
            metadata.importXMPMetadata(xmp(safeTitle));
            doc.getDocumentCatalog().setMetadata(metadata);
            PDOutputIntent intent = new PDOutputIntent(doc,
                    new ByteArrayInputStream(icc));
            intent.setInfo("sRGB IEC61966-2.1");
            intent.setOutputCondition("sRGB IEC61966-2.1");
            intent.setOutputConditionIdentifier("sRGB");
            intent.setRegistryName("http://www.color.org");
            doc.getDocumentCatalog().addOutputIntent(intent);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        } finally {
            PdfKit.close(doc);
        }
    }

    private static byte[] readIcc(Context context) throws IOException {
        InputStream in = context.getAssets().open(ICC_ASSET);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int got;
            while ((got = in.read(buffer)) > 0) {
                out.write(buffer, 0, got);
            }
            byte[] data = out.toByteArray();
            if (data.length < 128 || data[36] != 'a' || data[37] != 'c'
                    || data[38] != 's' || data[39] != 'p') {
                throw new IOException("The sRGB profile is not valid");
            }
            return data;
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static byte[] xmp(String title) throws IOException {
        String x = "<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n"
                + "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n"
                + " <rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">\n"
                + "  <rdf:Description rdf:about=\"\""
                + " xmlns:pdfaid=\"http://www.aiim.org/pdfa/ns/id/\""
                + " xmlns:dc=\"http://purl.org/dc/elements/1.1/\""
                + " xmlns:xmp=\"http://ns.adobe.com/xap/1.0/\""
                + " xmlns:pdf=\"http://ns.adobe.com/pdf/1.3/\">\n"
                + "   <pdfaid:part>2</pdfaid:part>\n"
                + "   <pdfaid:conformance>B</pdfaid:conformance>\n"
                + "   <dc:title><rdf:Alt><rdf:li xml:lang=\"x-default\">"
                + escape(title) + "</rdf:li></rdf:Alt></dc:title>\n"
                + "   <dc:creator><rdf:Seq><rdf:li>EverythingMoe</rdf:li></rdf:Seq></dc:creator>\n"
                + "   <xmp:CreatorTool>EverythingMoe</xmp:CreatorTool>\n"
                + "   <pdf:Producer>EverythingMoe archive copy (PDF/A-2b)</pdf:Producer>\n"
                + "  </rdf:Description>\n"
                + " </rdf:RDF>\n"
                + "</x:xmpmeta>\n"
                + "<?xpacket end=\"w\"?>";
        return x.getBytes("UTF-8");
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
