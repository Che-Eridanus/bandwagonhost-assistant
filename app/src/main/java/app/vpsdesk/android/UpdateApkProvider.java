package app.vpsdesk.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

public final class UpdateApkProvider extends ContentProvider {
    static final String MIME_TYPE = "application/vnd.android.package-archive";
    private static final String FILE_NAME = "assistant-update.apk";

    static Uri uri(Context context) {
        return new Uri.Builder().scheme("content")
                .authority(context.getPackageName() + ".update").appendPath(FILE_NAME).build();
    }

    static File file(Context context) {
        return new File(context.getCacheDir(), FILE_NAME);
    }

    @Override public boolean onCreate() {
        return true;
    }

    @Override public String getType(Uri request) {
        return uri(getContext()).equals(request) ? MIME_TYPE : null;
    }

    @Override public ParcelFileDescriptor openFile(Uri request, String mode) throws FileNotFoundException {
        if (!uri(getContext()).equals(request) || !"r".equals(mode)) {
            throw new FileNotFoundException();
        }
        return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri request, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        if (!uri(getContext()).equals(request)) {
            throw new IllegalArgumentException("Unsupported update URI");
        }
        String[] columns = projection == null
                ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        File apk = file(getContext());
        if (apk.isFile()) {
            Object[] row = new Object[columns.length];
            for (int i = 0; i < columns.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) {
                    row[i] = "BandwagonHost-Assistant.apk";
                } else if (OpenableColumns.SIZE.equals(columns[i])) {
                    row[i] = apk.length();
                }
            }
            cursor.addRow(row);
        }
        return cursor;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }
}
