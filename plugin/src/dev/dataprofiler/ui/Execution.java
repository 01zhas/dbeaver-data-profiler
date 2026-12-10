package dev.dataprofiler.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.swt.widgets.Display;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCResultSet;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCStatement;
import org.jkiss.dbeaver.model.exec.DBCStatementType;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

import dev.dataprofiler.db.DbPlanner;

/**
 * One background run per view. Starting a new run cancels the previous one, and nothing a cancelled or
 * replaced run publishes reaches the UI.
 */
final class Execution {
	enum Outcome {
		DONE, CANCELLED, TIMED_OUT, FAILED
	}

	interface Work {
		void run(Context context) throws Exception;
	}

	/** Handed to the work; every method is safe to call from the job thread. */
	final class Context {
		private final Run run;
		final DBRProgressMonitor monitor;

		private Context(Run run, DBRProgressMonitor monitor) {
			this.run = run;
			this.monitor = monitor;
		}

		BooleanSupplier cancelled() {
			return () -> monitor.isCanceled() || run != current;
		}

		void publish(Runnable ui) {
			Display display = Execution.this.display;
			if (!display.isDisposed()) {
				display.asyncExec(() -> {
					if (run == current && !run.stopped) {
						ui.run();
					}
				});
			}
		}

		/** Runs read-only queries on the editor's own execution context (so temporary tables are visible). */
		DbPlanner.Runner runner(DBCExecutionContext context, int timeoutSeconds) {
			return sql -> {
				if (cancelled().getAsBoolean()) {
					throw new CancellationException();
				}
				try (DBCSession session = context.openSession(monitor, DBCExecutionPurpose.UTIL, "Data Profiler");
						DBCStatement statement = session.prepareStatement(DBCStatementType.QUERY, sql, false, false, false)) {
					try {
						statement.setStatementTimeout(timeoutSeconds);
					} catch (Exception e) {
						// the driver has no statement timeout; the timer below still cancels
					}
					List<Object[]> rows = new ArrayList<>();
					if (statement.executeStatement()) {
						try (DBCResultSet result = statement.openResultSet()) {
							int columns = result.getMeta().getAttributes().size();
							while (result.nextRow()) {
								Object[] row = new Object[columns];
								for (int i = 0; i < columns; i++) {
									row[i] = result.getAttributeValue(i);
								}
								rows.add(row);
							}
						}
					}
					return rows;
				}
			};
		}
	}

	private static final class Run {
		volatile boolean stopped;
		volatile boolean timedOut;
		long started = System.nanoTime();
	}

	private final Display display;
	private volatile Run current;
	private Job job;

	Execution(Display display) {
		this.display = display;
	}

	boolean running() {
		return job != null;
	}

	/**
	 * @param timeoutSeconds 0 for local work without a timeout
	 * @param finished       called on the UI thread exactly once with the outcome, unless a newer run replaced this one
	 */
	void start(String name, int timeoutSeconds, Work work, TriFinish finished) {
		cancel();
		Run run = new Run();
		current = run;
		AbstractJob next = new AbstractJob(name) {
			@Override
			protected IStatus run(DBRProgressMonitor monitor) {
				Outcome outcome = Outcome.DONE;
				String message = "";
				try {
					work.run(new Context(run, monitor));
					if (monitor.isCanceled()) {
						outcome = Outcome.CANCELLED;
					}
				} catch (CancellationException e) {
					outcome = Outcome.CANCELLED;
				} catch (Throwable e) {
					outcome = monitor.isCanceled() ? Outcome.CANCELLED : Outcome.FAILED;
					message = e.getMessage() == null ? e.toString() : e.getMessage();
				}
				if (run.timedOut) {
					outcome = Outcome.TIMED_OUT;
				}
				Outcome result = outcome;
				String text = message;
				long millis = (System.nanoTime() - run.started) / 1_000_000;
				if (!display.isDisposed()) {
					display.asyncExec(() -> {
						if (run == current && !run.stopped) {
							job = null;
							finished.accept(result, text, millis);
						}
					});
				}
				return Status.OK_STATUS;
			}
		};
		next.setSystem(false);
		next.setUser(false);
		job = next;
		next.schedule();
		if (timeoutSeconds > 0) {
			Job timer = new Job("Data Profiler timeout") {
				@Override
				protected IStatus run(IProgressMonitor monitor) {
					if (run == current && next.getState() != Job.NONE) {
						run.timedOut = true;
						next.cancel(); // AbstractJob also cancels the running statement
					}
					return Status.OK_STATUS;
				}
			};
			timer.setSystem(true);
			timer.schedule(timeoutSeconds * 1000L);
		}
	}

	/**
	 * Hands the FROM clause of a database run to {@code ready}, on the UI thread. Adding the grid's filters to a query
	 * may read metadata from the database, so that case runs as a cancellable job; otherwise it is immediate.
	 */
	void prepare(Source.Pushdown pushdown, int timeoutSeconds, java.util.function.Consumer<String> ready,
			java.util.function.Consumer<String> failed) {
		if (pushdown.filter() == null) {
			String from;
			try {
				from = pushdown.source(new org.jkiss.dbeaver.model.runtime.VoidProgressMonitor());
			} catch (Exception e) {
				failed.accept(e.getMessage());
				return;
			}
			ready.accept(from);
			return;
		}
		String[] from = new String[1];
		start("Data Profiler: prepare query", timeoutSeconds, context -> from[0] = pushdown.source(context.monitor),
				(outcome, message, millis) -> {
					if (outcome == Outcome.DONE) {
						ready.accept(from[0]);
					} else {
						failed.accept(outcome == Outcome.TIMED_OUT ? "timed out" : outcome == Outcome.CANCELLED ? "cancelled" : message);
					}
				});
	}

	/** Asks the running job to stop and reports it as cancelled; later messages from it are ignored. */
	boolean cancel() {
		Job running = job;
		job = null;
		if (running == null) {
			return false;
		}
		current.stopped = true;
		running.cancel();
		return true;
	}

	/** For tests and the status line. */
	Job job() {
		return job;
	}

	interface TriFinish {
		void accept(Outcome outcome, String message, long millis);
	}
}
