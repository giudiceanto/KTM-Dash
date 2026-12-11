package it.antoniogiudice.ktm690dash;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.EditText;

/** Text inputs stay in the DashOS dialog, even with a landscape keyboard. */
final class InlineEditText extends EditText {
    InlineEditText(Context context) {
        super(context);
    }

    @Override public InputConnection onCreateInputConnection(EditorInfo attrs) {
        InputConnection connection = super.onCreateInputConnection(attrs);
        if (connection != null) {
            // Preserve each field's action and input type, even if configured after construction.
            attrs.imeOptions |= EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_FLAG_NO_EXTRACT_UI;
        }
        return connection;
    }

    static void showDialog(AlertDialog dialog) {
        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        dialog.show();
    }
}
