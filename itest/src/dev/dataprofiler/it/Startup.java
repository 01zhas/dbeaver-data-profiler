package dev.dataprofiler.it;

import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IStartup;

/** Runs the in-workbench suite when DATAPROFILER_ITEST is set. Not shipped. */
public class Startup implements IStartup {
	@Override
	public void earlyStartup() {
		if (System.getenv("DATAPROFILER_ITEST") == null) {
			return;
		}
		Display d = Display.getDefault();
		Thread t = new Thread(() -> {
			try {
				Thread.sleep(15000); // let DBeaver finish opening its window
			} catch (InterruptedException e) {
				return;
			}
			d.asyncExec(() -> new Suite().runAll());
		}, "dataprofiler-it");
		t.setDaemon(true);
		t.start();
	}
}
