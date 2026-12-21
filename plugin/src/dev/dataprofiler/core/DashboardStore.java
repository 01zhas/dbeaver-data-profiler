package dev.dataprofiler.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/** One JSON file per dashboard in a folder. Writes are atomic, so a crash never leaves a half-written dashboard. */
public final class DashboardStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private final Path folder;

	public DashboardStore(Path folder) {
		this.folder = folder;
	}

	private Path file(String id) {
		if (!id.matches("[A-Za-z0-9-]+")) {
			throw new IllegalArgumentException("Bad dashboard id");
		}
		return folder.resolve(id + ".json");
	}

	public List<Dashboard> list() {
		List<Dashboard> out = new ArrayList<>();
		if (Files.isDirectory(folder)) {
			try (Stream<Path> files = Files.list(folder)) {
				for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".json"))::iterator) {
					try {
						out.add(parse(Files.readString(p, StandardCharsets.UTF_8)));
					} catch (Exception e) {
						// a damaged file must not hide the other dashboards
					}
				}
			} catch (IOException e) {
				// unreadable folder: show nothing
			}
		}
		out.sort(Comparator.comparing((Dashboard d) -> d.name.toLowerCase(java.util.Locale.ROOT)));
		return out;
	}

	public Dashboard load(String id) {
		try {
			return parse(Files.readString(file(id), StandardCharsets.UTF_8));
		} catch (IOException e) {
			return null;
		}
	}

	public void save(Dashboard d) throws IOException {
		Files.createDirectories(folder);
		Path target = file(d.id);
		Path tmp = folder.resolve(d.id + ".json.tmp");
		Files.writeString(tmp, GSON.toJson(d), StandardCharsets.UTF_8);
		try {
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (java.nio.file.AtomicMoveNotSupportedException e) {
			Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	public void delete(String id) throws IOException {
		Files.deleteIfExists(file(id));
	}

	/** Reads a dashboard file chosen by the user; it gets a new id so an import never overwrites a dashboard. */
	public Dashboard importFile(Path source) throws IOException {
		Dashboard d = parse(Files.readString(source, StandardCharsets.UTF_8));
		d.id = java.util.UUID.randomUUID().toString();
		save(d);
		return d;
	}

	public static void export(Dashboard d, Path target) throws IOException {
		Files.writeString(target, GSON.toJson(d), StandardCharsets.UTF_8);
	}

	static Dashboard parse(String json) {
		Dashboard d = GSON.fromJson(json, Dashboard.class);
		if (d == null || d.id == null || d.widgets == null) {
			throw new IllegalArgumentException("Not a dashboard file");
		}
		d.widgets.removeIf(w -> w == null);
		for (Dashboard.Widget w : d.widgets) {
			w.view = w.view == null ? Dashboard.View.AUTO : w.view;
			w.title = w.title == null ? "" : w.title;
			w.sql = w.sql == null ? "" : w.sql;
			w.x = w.x == null ? "" : w.x;
			w.y = w.y == null ? "" : w.y;
			w.dataSourceId = w.dataSourceId == null ? "" : w.dataSourceId;
			w.dataSourceName = w.dataSourceName == null ? "" : w.dataSourceName;
			if (w.id == null) {
				w.id = java.util.UUID.randomUUID().toString();
			}
		}
		if (d.name == null || d.name.isBlank()) {
			d.name = "Dashboard";
		}
		return d;
	}
}
