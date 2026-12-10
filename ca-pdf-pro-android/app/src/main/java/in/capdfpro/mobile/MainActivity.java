package in.capdfpro.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.GestureDetector;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final int OPEN = 1;
    private static final int SAVE = 2;
    private static final int ADD = 3;
    private final ArrayList<Uri> sources = new ArrayList<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<Button> buttons = new ArrayList<>();
    private PdfTools pdf;
    private TextView files;
    private TextView status;
    private ImageView preview;
    private Button fullPage;
    private Dialog viewer;
    private ImageView viewerImage;
    private TextView viewerStatus;
    private Button viewerPrevious;
    private Button viewerNext;
    private final Matrix viewerMatrix = new Matrix();
    private float zoom = 1f;
    private float panX;
    private float panY;
    private EditText pages;
    private Spinner rotation;
    private int page;
    private int pageCount;
    private boolean busy;
    private File pending;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        PDFBoxResourceLoader.init(getApplicationContext());
        pdf = new PdfTools(getContentResolver(), getCacheDir());
        if (state != null) {
            ArrayList<Uri> saved = state.getParcelableArrayList("sources");
            if (saved != null) sources.addAll(saved);
            page = state.getInt("page");
            String pendingPath = state.getString("pending");
            if (pendingPath != null) pending = new File(pendingPath);
        }

        ScrollView scroll = new ScrollView(this);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(20), dp(20), dp(28));
        layout.setBackgroundColor(Color.rgb(245, 247, 252));
        scroll.addView(layout);
        setContentView(scroll);

        label(layout, "CA PDF Pro", 29);
        button(layout, "Open PDFs", () -> pick(OPEN));
        button(layout, "Add PDFs to merge", () -> pick(ADD));
        files = label(layout, "Choose one or more PDFs.", 15);
        status = label(layout, "", 15);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        preview = new ImageView(this);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription("PDF page preview");
        preview.setVisibility(View.GONE);
        preview.setOnClickListener(view -> openViewer());
        fullPage = new Button(this);
        fullPage.setAllCaps(false);
        fullPage.setText("Full page");
        fullPage.setVisibility(View.GONE);
        fullPage.setOnClickListener(view -> openViewer());
        layout.addView(fullPage, new LinearLayout.LayoutParams(-1, dp(48)));
        LinearLayout navigation = new LinearLayout(this);
        layout.addView(navigation);
        button(navigation, "Previous page", () -> showPage(page - 1));
        button(navigation, "Next page", () -> showPage(page + 1));

        label(layout, "Extract, reorder or rotate pages", 18);
        pages = new EditText(this);
        pages.setHint("All pages, or enter 3,1-2");
        pages.setSingleLine(true);
        layout.addView(pages, new LinearLayout.LayoutParams(-1, -2));
        rotation = new Spinner(this);
        rotation.setContentDescription("Page rotation");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"Original rotation", "Rotate right 90°", "Rotate 180°", "Rotate left 90°"});
        rotation.setAdapter(adapter);
        layout.addView(rotation, new LinearLayout.LayoutParams(-1, dp(48)));
        button(layout, "Save selected pages as PDF", () -> export(false));
        button(layout, "Export selected text as TXT", () -> export(true));
        button(layout, "Merge PDFs in listed order", this::merge);
        layout.addView(preview, new LinearLayout.LayoutParams(-1, dp(285)));
        if (state != null) {
            pages.setText(state.getString("pages", ""));
            rotation.setSelection(state.getInt("rotation"));
        }
        updateFiles();
        if (!sources.isEmpty() && pending == null) showPage(page);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putParcelableArrayList("sources", sources);
        state.putInt("page", page);
        state.putString("pages", pages.getText().toString());
        state.putInt("rotation", rotation.getSelectedItemPosition());
        if (pending != null) state.putString("pending", pending.getAbsolutePath());
    }

    private void pick(int code) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("application/pdf");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        startActivityForResult(intent, code);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == SAVE) {
            File output = pending;
            pending = null;
            if (output == null) return;
            Uri target = result == RESULT_OK && data != null ? data.getData() : null;
            if (target == null) {
                output.delete();
                status.setText("Save cancelled.");
                return;
            }
            if (sources.contains(target)) {
                output.delete();
                status.setText("Choose a new output file to protect the original.");
                return;
            }
            run("Saving…", () -> {
                try { pdf.save(output, target); }
                finally { output.delete(); }
                return target;
            }, saved -> status.setText("Saved " + filename(saved)));
            return;
        }
        if ((request != OPEN && request != ADD) || result != RESULT_OK || data == null) return;
        ClipData chosen = data.getClipData();
        if (chosen == null && data.getData() == null) return;
        if (request == OPEN) {
            sources.clear();
            page = 0;
            pageCount = 0;
            preview.setImageDrawable(null);
            preview.setVisibility(View.GONE);
            fullPage.setVisibility(View.GONE);
            pages.setText("");
        }
        if (chosen != null) {
            for (int i = 0; i < chosen.getItemCount(); i++) add(chosen.getItemAt(i).getUri());
        } else {
            add(data.getData());
        }
        updateFiles();
        showPage(page);
    }

    private void add(Uri uri) {
        if (uri == null || sources.contains(uri)) return;
        try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException ignored) { /* Some providers grant only temporary access. */ }
        sources.add(uri);
    }

    private void showPage(int index) {
        if (sources.isEmpty() || busy) return;
        if (index < 0 || (pageCount > 0 && index >= pageCount)) return;
        Uri first = sources.get(0);
        if (viewerStatus != null) viewerStatus.setText("Rendering page…");
        run("Rendering page…", () -> pdf.preview(first, index), result -> {
            page = index;
            pageCount = result.pageCount();
            preview.setImageBitmap(result.bitmap());
            preview.setVisibility(View.VISIBLE);
            fullPage.setVisibility(View.VISIBLE);
            status.setText("First PDF · Page " + (page + 1) + " of " + pageCount);
            refreshViewer();
        });
    }

    private void openViewer() {
        if (busy || preview.getDrawable() == null || viewer != null) return;
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_Light_NoActionBar_Fullscreen);
        viewer = dialog;
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(Color.rgb(31, 41, 55));
        viewerImage = new ImageView(this);
        viewerImage.setScaleType(ImageView.ScaleType.MATRIX);
        viewerImage.setContentDescription("Full PDF page");
        viewerImage.setOnClickListener(view -> {});
        viewerImage.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> updateViewerMatrix());
        ScaleGestureDetector pinch = new ScaleGestureDetector(this,
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(ScaleGestureDetector detector) {
                        setZoom(zoom * detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                        return true;
                    }
                });
        GestureDetector drag = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(android.view.MotionEvent event) { return true; }
            @Override public boolean onSingleTapUp(android.view.MotionEvent event) {
                viewerImage.performClick();
                return true;
            }
            @Override public boolean onScroll(android.view.MotionEvent start, android.view.MotionEvent end,
                                              float dx, float dy) {
                if (!pinch.isInProgress() && end.getPointerCount() == 1 && zoom > 1f) {
                    panX -= dx;
                    panY -= dy;
                    updateViewerMatrix();
                }
                return true;
            }
        });
        viewerImage.setOnTouchListener((view, event) -> {
            pinch.onTouchEvent(event);
            drag.onTouchEvent(event);
            return true;
        });
        screen.addView(viewerImage, new LinearLayout.LayoutParams(-1, 0, 1));
        viewerStatus = label(screen, "", 15);
        viewerStatus.setTextColor(Color.WHITE);
        viewerStatus.setGravity(android.view.Gravity.CENTER);
        viewerStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout zoomControls = new LinearLayout(this);
        screen.addView(zoomControls);
        viewerButton(zoomControls, "Zoom out", () -> zoomAtCenter(zoom / 1.4f));
        viewerButton(zoomControls, "Fit page", () -> zoomAtCenter(1f));
        viewerButton(zoomControls, "Zoom in", () -> zoomAtCenter(zoom * 1.4f));
        LinearLayout navigation = new LinearLayout(this);
        screen.addView(navigation);
        viewerPrevious = viewerButton(navigation, "Previous", () -> showPage(page - 1));
        viewerButton(navigation, "Close", dialog::dismiss);
        viewerNext = viewerButton(navigation, "Next", () -> showPage(page + 1));
        dialog.setContentView(screen);
        dialog.setOnDismissListener(ignored -> {
            viewer = null;
            viewerImage = null;
            viewerStatus = null;
            viewerPrevious = null;
            viewerNext = null;
        });
        refreshViewer();
        dialog.show();
    }

    private Button viewerButton(LinearLayout row, String title, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setOnClickListener(view -> action.run());
        row.addView(button, new LinearLayout.LayoutParams(0, dp(56), 1));
        return button;
    }

    private void refreshViewer() {
        if (viewer == null) return;
        BitmapDrawable pageImage = (BitmapDrawable) preview.getDrawable();
        if (pageImage != null && (!(viewerImage.getDrawable() instanceof BitmapDrawable)
                || ((BitmapDrawable) viewerImage.getDrawable()).getBitmap() != pageImage.getBitmap())) {
            zoom = 1f;
            panX = 0;
            panY = 0;
            viewerImage.setImageDrawable(new BitmapDrawable(getResources(), pageImage.getBitmap()));
            updateViewerMatrix();
        }
        viewerStatus.setText("Page " + (page + 1) + " of " + pageCount);
        viewerPrevious.setEnabled(!busy && page > 0);
        viewerNext.setEnabled(!busy && page + 1 < pageCount);
    }

    private void zoomAtCenter(float target) {
        setZoom(target, viewerImage.getWidth() / 2f, viewerImage.getHeight() / 2f);
    }

    private void setZoom(float target, float x, float y) {
        float next = Math.max(1f, Math.min(5f, target));
        float ratio = next / zoom;
        float centerX = viewerImage.getWidth() / 2f;
        float centerY = viewerImage.getHeight() / 2f;
        panX = (panX + centerX - x) * ratio + x - centerX;
        panY = (panY + centerY - y) * ratio + y - centerY;
        zoom = next;
        updateViewerMatrix();
    }

    private void updateViewerMatrix() {
        if (viewerImage == null || viewerImage.getDrawable() == null) return;
        int width = viewerImage.getWidth();
        int height = viewerImage.getHeight();
        if (width == 0 || height == 0) return;
        int imageWidth = viewerImage.getDrawable().getIntrinsicWidth();
        int imageHeight = viewerImage.getDrawable().getIntrinsicHeight();
        float scale = zoom * Math.min((float) width / imageWidth, (float) height / imageHeight);
        float excessX = scale * imageWidth - width;
        float excessY = scale * imageHeight - height;
        float limitX = Math.max(0, excessX / 2);
        float limitY = Math.max(0, excessY / 2);
        panX = Math.max(-limitX, Math.min(limitX, panX));
        panY = Math.max(-limitY, Math.min(limitY, panY));
        viewerMatrix.setScale(scale, scale);
        viewerMatrix.postTranslate(-excessX / 2 + panX, -excessY / 2 + panY);
        viewerImage.setImageMatrix(viewerMatrix);
    }

    private void export(boolean text) {
        if (sources.isEmpty()) {
            status.setText("Open a PDF first.");
            return;
        }
        Uri source = sources.get(0);
        String selection = pages.getText().toString();
        int degrees = rotation.getSelectedItemPosition() * 90;
        prepare(text ? "extracted-text.txt" : "selected-pages.pdf", output -> {
            if (text) pdf.text(source, selection, output);
            else pdf.organise(source, selection, degrees, output);
        });
    }

    private void merge() {
        if (sources.size() < 2) {
            status.setText("Add at least two PDFs to merge.");
            return;
        }
        List<Uri> ordered = new ArrayList<>(sources);
        new AlertDialog.Builder(this)
                .setTitle("Merge in this order?")
                .setMessage(files.getText())
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Merge", (dialog, choice) ->
                        prepare("merged.pdf", output -> pdf.merge(ordered, output)))
                .show();
    }

    private void prepare(String name, FileOperation operation) {
        run("Preparing " + name + "…", () -> {
            File output = File.createTempFile("capdf-", ".tmp", getCacheDir());
            try {
                operation.write(output);
                return output;
            } catch (Exception failure) {
                output.delete();
                throw failure;
            }
        }, output -> {
            pending = output;
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType(name.endsWith(".pdf") ? "application/pdf" : "text/plain");
            intent.putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(intent, SAVE);
        });
    }

    private <T> void run(String message, Callable<T> action, Consumer<T> complete) {
        if (busy) return;
        busy = true;
        status.setText(message);
        buttons.forEach(button -> button.setEnabled(false));
        if (viewer != null) {
            viewerPrevious.setEnabled(false);
            viewerNext.setEnabled(false);
        }
        worker.execute(() -> {
            try {
                T result = action.call();
                runOnUiThread(() -> {
                    if (isDestroyed()) {
                        if (result instanceof File) ((File) result).delete();
                        return;
                    }
                    endWork();
                    complete.accept(result);
                });
            } catch (Exception problem) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    endWork();
                    String detail = problem.getLocalizedMessage();
                    status.setText(detail == null ? "The PDF operation could not be completed." : detail);
                    refreshViewer();
                    if (viewerStatus != null) viewerStatus.setText(status.getText());
                });
            }
        });
    }

    private void endWork() {
        busy = false;
        buttons.forEach(button -> button.setEnabled(true));
    }

    private void updateFiles() {
        if (sources.isEmpty()) return;
        ArrayList<String> names = new ArrayList<>();
        for (int index = 0; index < sources.size(); index++) {
            names.add((index + 1) + ". " + filename(sources.get(index)));
        }
        files.setText(String.join("\n", names));
    }

    private String filename(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException ignored) { /* The provider may omit display metadata. */ }
        return "PDF document";
    }

    private TextView label(LinearLayout layout, String text, int size) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(Color.rgb(24, 38, 65));
        label.setPadding(0, dp(8), 0, dp(8));
        layout.addView(label);
        return label;
    }

    private void button(LinearLayout layout, String text, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(text);
        button.setOnClickListener(view -> action.run());
        int width = layout.getOrientation() == LinearLayout.HORIZONTAL ? 0 : -1;
        layout.addView(button, new LinearLayout.LayoutParams(width, dp(48), width == 0 ? 1 : 0));
        buttons.add(button);
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    @Override protected void onDestroy() {
        if (viewer != null) viewer.dismiss();
        worker.shutdown();
        super.onDestroy();
    }

    @FunctionalInterface private interface FileOperation {
        void write(File output) throws Exception;
    }
}
