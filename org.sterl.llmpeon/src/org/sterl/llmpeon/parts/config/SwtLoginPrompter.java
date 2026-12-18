package org.sterl.llmpeon.parts.config;

import java.util.function.Consumer;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.swt.widgets.Display;

public final class SwtLoginPrompter implements LoginPrompter {
    @Override public void ask(String server, Consumer<Boolean> answer) {
        Display.getDefault().asyncExec(() -> {
            var display = Display.getDefault();
            var dialog = new MessageDialog(display.getActiveShell(), "MCP login", null,
                    "Server '" + server + "' requires OAuth2 login.", MessageDialog.QUESTION,
                    new String[] {"Login", "Cancel"}, 0);
            answer.accept(dialog.open() == 0);
        });
    }
}
