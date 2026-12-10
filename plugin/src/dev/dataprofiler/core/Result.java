package dev.dataprofiler.core;

import java.util.List;

/** Outcome of one metric. {@code value} is a Number or String; frequency tables and histograms use {@code rows}. */
public record Result(Metric metric, Status status, Object value, List<Row> rows, String note) {

	public enum Status {
		COMPLETED, CACHED, UNSUPPORTED, FAILED, CANCELLED, TIMED_OUT
	}

	public record Row(String label, long count) {
	}

	public static Result of(Metric m, Object value) {
		return new Result(m, Status.COMPLETED, value, List.of(), "");
	}

	public static Result of(Metric m, Object value, String note) {
		return new Result(m, Status.COMPLETED, value, List.of(), note);
	}

	public static Result table(Metric m, List<Row> rows, String note) {
		return new Result(m, Status.COMPLETED, rows.size() + " rows", rows, note);
	}

	public static Result unsupported(Metric m, String why) {
		return new Result(m, Status.UNSUPPORTED, null, List.of(), why);
	}

	public static Result failed(Metric m, String why) {
		return new Result(m, Status.FAILED, null, List.of(), why);
	}

	public Result withStatus(Status s) {
		return new Result(metric, s, value, rows, note);
	}

	public String display() {
		return status == Status.COMPLETED || status == Status.CACHED ? Values.display(value) : "";
	}
}
