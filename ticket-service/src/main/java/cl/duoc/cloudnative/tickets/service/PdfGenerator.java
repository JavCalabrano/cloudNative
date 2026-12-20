package cl.duoc.cloudnative.tickets.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;

import cl.duoc.cloudnative.tickets.model.Ticket;

@Service
public class PdfGenerator {

    public byte[] generate(Ticket t) {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A5);
            pdf.addPage(page);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream c = new PDPageContentStream(pdf, page)) {
                float top = page.getMediaBox().getHeight() - 50;
                c.addRect(30, top - 330, page.getMediaBox().getWidth() - 60, 360);
                c.stroke();
                write(c, bold, 18, 45, top - 10, "TICKET DE EVENTO");
                write(c, bold, 14, 45, top - 40, t.eventName());
                String[] rows = {
                        "Evento ID: " + t.eventId(),
                        "Fecha del evento: " + t.eventDate(),
                        "Asiento: " + t.seat(),
                        "Comprador: " + t.buyerName(),
                        "Email: " + t.buyerEmail(),
                        "Precio: $" + t.price().toPlainString(),
                        "Estado: " + t.status(),
                        "Ticket N°: " + t.id()
                };
                float y = top - 80;
                for (String row : rows) {
                    write(c, regular, 11, 45, y, row);
                    y -= 26;
                }
            }
            pdf.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo generar el PDF", e);
        }
    }

    private static void write(PDPageContentStream c, PDType1Font font, float size, float x, float y, String text)
            throws IOException {
        c.beginText();
        c.setFont(font, size);
        c.newLineAtOffset(x, y);
        c.showText(safe(text));
        c.endText();
    }

    /** Las fuentes estándar de PDF solo soportan WinAnsi: quitamos tildes y caracteres raros. */
    private static String safe(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("[^ -~°]", "?");
    }
}
