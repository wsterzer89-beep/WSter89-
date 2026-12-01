package de.dokumentenpilot.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Exposes only synthetic fixtures in the standalone test APK process. */
public class SynthetischeImportQuelle extends ContentProvider {
    private byte[] pdf;

    @Override public boolean onCreate() {
        PdfDocument document = new PdfDocument();
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Paint paint = new Paint();
            paint.setColor(Color.BLACK);
            paint.setStrokeWidth(2f);
            for (int pageNumber = 1; pageNumber <= 2; pageNumber++) {
                PdfDocument.Page page =
                    document.startPage(new PdfDocument.PageInfo.Builder(100, 100, pageNumber).create());
                page.getCanvas().drawLine(20f, 20f, 80f, 80f, paint);
                document.finishPage(page);
            }
            document.writeTo(output);
            pdf = output.toByteArray();
            return true;
        } catch (IOException error) {
            throw new IllegalStateException(error);
        } finally {
            document.close();
        }
    }

    @Override public String getType(Uri uri) {
        return "/scan".equals(uri.getPath()) ? "application/x-generated" : "application/pdf";
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        if ("/scan".equals(uri.getPath())) throw new UnsupportedOperationException();
        MatrixCursor cursor = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        cursor.addRow(new Object[]{"Synthetischer geteilter Scan.pdf", pdf.length});
        return cursor;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        boolean scan = "/scan".equals(uri.getPath());
        if (!"r".equals(mode) || (!scan && !"/pdf".equals(uri.getPath()))) throw new FileNotFoundException();
        final ParcelFileDescriptor[] pipe;
        try {
            pipe = ParcelFileDescriptor.createPipe();
        } catch (IOException error) {
            FileNotFoundException failure = new FileNotFoundException("Cannot create test fixture stream");
            failure.initCause(error);
            throw failure;
        }
        new Thread(() -> writeFixture(pipe[1], scan)).start();
        return pipe[0];
    }

    private void writeFixture(ParcelFileDescriptor target, boolean scan) {
        try (ParcelFileDescriptor.AutoCloseOutputStream output =
                 new ParcelFileDescriptor.AutoCloseOutputStream(target)) {
            if (!scan) {
                output.write(pdf);
                return;
            }
            Matcher pointer = Pattern.compile("startxref\\s+(\\d+)").matcher(
                new String(pdf, StandardCharsets.ISO_8859_1));
            if (!pointer.find()) throw new IllegalStateException("Missing xref in generated PDF");
            int xref = Integer.parseInt(pointer.group(1));
            byte[] padding = new byte[1024 * 1024];
            Arrays.fill(padding, (byte) ' ');
            output.write(pdf, 0, xref);
            for (int i = 0; i < 21; i++) output.write(padding);
            output.write(pdf, xref, pointer.start() - xref);
            output.write(("startxref\n" + (xref + 21 * padding.length)).getBytes(StandardCharsets.US_ASCII));
            output.write(pdf, pointer.end(), pdf.length - pointer.end());
        } catch (IOException ignored) {
            // The test may cancel and close the read side early.
        }
    }

    @Override public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
