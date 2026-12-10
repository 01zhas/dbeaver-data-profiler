import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;

/**
 * Crops the screenshots of an integration run into docs/media and joins some of them into demo.gif.
 *   java tools/Media.java build/it-out docs/media
 */
public class Media {
	public static void main(String[] args) throws Exception {
		File in = new File(args[0]), out = new File(args[1]);
		// the editor area of the 1600x1000 test display: x, y, width, height
		int[] results = { 404, 150, 834, 818 };
		int[] editor = { 404, 84, 834, 884 };
		String[][] shots = { { "shot-12-tall-profile", "profile" }, { "shot-14-tall-bar", "chart-bar" }, { "shot-16-donut", "chart-donut" },
				{ "shot-17-histogram", "chart-histogram" }, { "shot-15-drill-down", "drill-down" } };
		BufferedImage[] frames = new BufferedImage[shots.length];
		for (int i = 0; i < shots.length; i++) {
			frames[i] = crop(new File(in, shots[i][0] + ".png"), results);
			ImageIO.write(frames[i], "png", new File(out, shots[i][1] + ".png"));
		}
		ImageIO.write(crop(new File(in, "shot-dialog.png"), editor), "png", new File(out, "database-confirm.png"));
		ImageIO.write(crop(new File(in, "shot-11-dark-chart.png"), editor), "png", new File(out, "dark-narrow.png"));
		gif(frames, new File(out, "demo.gif"), 250);
	}

	private static BufferedImage crop(File file, int[] r) throws Exception {
		BufferedImage source = ImageIO.read(file);
		BufferedImage out = new BufferedImage(r[2], r[3], BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics();
		g.drawImage(source.getSubimage(r[0], r[1], r[2], r[3]), 0, 0, null);
		g.dispose();
		return out;
	}

	private static void gif(BufferedImage[] frames, File file, int hundredths) throws Exception {
		ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
		file.delete();
		try (var stream = ImageIO.createImageOutputStream(file)) {
			writer.setOutput(stream);
			writer.prepareWriteSequence(null);
			for (BufferedImage frame : frames) {
				IIOMetadata meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(frame), null);
				String format = meta.getNativeMetadataFormatName();
				IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree(format);
				IIOMetadataNode control = node(root, "GraphicControlExtension");
				control.setAttribute("disposalMethod", "none");
				control.setAttribute("userInputFlag", "FALSE");
				control.setAttribute("transparentColorFlag", "FALSE");
				control.setAttribute("delayTime", Integer.toString(hundredths));
				control.setAttribute("transparentColorIndex", "0");
				IIOMetadataNode extension = new IIOMetadataNode("ApplicationExtension");
				extension.setAttribute("applicationID", "NETSCAPE");
				extension.setAttribute("authenticationCode", "2.0");
				extension.setUserObject(new byte[] { 1, 0, 0 });
				node(root, "ApplicationExtensions").appendChild(extension);
				meta.setFromTree(format, root);
				writer.writeToSequence(new IIOImage(frame, null, meta), null);
			}
			writer.endWriteSequence();
		}
	}

	private static IIOMetadataNode node(IIOMetadataNode root, String name) {
		for (int i = 0; i < root.getLength(); i++) {
			if (root.item(i).getNodeName().equals(name)) {
				return (IIOMetadataNode) root.item(i);
			}
		}
		IIOMetadataNode node = new IIOMetadataNode(name);
		root.appendChild(node);
		return node;
	}
}
