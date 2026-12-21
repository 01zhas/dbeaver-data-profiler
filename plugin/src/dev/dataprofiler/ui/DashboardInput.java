package dev.dataprofiler.ui;

import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IPersistableElement;

/** Identifies a dashboard by id, so opening it twice shows the same tab. */
final class DashboardInput implements IEditorInput {
	private final String id;
	private final String name;

	DashboardInput(String id, String name) {
		this.id = id;
		this.name = name;
	}

	String id() {
		return id;
	}

	@Override
	public boolean exists() {
		return true;
	}

	@Override
	public ImageDescriptor getImageDescriptor() {
		return null;
	}

	@Override
	public String getName() {
		return name;
	}

	@Override
	public IPersistableElement getPersistable() {
		return null;
	}

	@Override
	public String getToolTipText() {
		return "Dashboard " + name;
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	@Override
	public Object getAdapter(Class adapter) {
		return adapter.isInstance(this) ? this : null;
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof DashboardInput i && i.id.equals(id);
	}

	@Override
	public int hashCode() {
		return id.hashCode();
	}
}
