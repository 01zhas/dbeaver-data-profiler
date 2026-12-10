package dev.dataprofiler.core;

import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Cooperative cancellation for loops over rows. */
public final class Cancel {
	private Cancel() {
	}

	public static void check(int row, BooleanSupplier cancelled) {
		if ((row & 0x1FFF) == 0 && cancelled.getAsBoolean()) {
			throw new CancellationException();
		}
	}
}
