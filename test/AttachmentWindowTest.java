import java.awt.Component;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.TransferHandler.TransferSupport;

/** Dropping files onto the details of an application. */
final class AttachmentWindowTest extends WindowTest {
    private record DroppedFiles(List<File> files) implements Transferable {
        @Override public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[] {DataFlavor.javaFileListFlavor}; }
        @Override public boolean isDataFlavorSupported(DataFlavor flavor) { return flavor.equals(DataFlavor.javaFileListFlavor); }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) {
                throw new UnsupportedFlavorException(flavor);
            }
            return files;
        }
    }

    @Override
    protected void run() throws Exception {
        store.save(job("Role", "Acme", "example.com", ApplicationStatus.APPLIED, "").withFollowUp(null, "Some notes"));
        start();
        everyPartAcceptsDrops("light");
        var folder = Files.createTempDirectory("drop");
        File resume = Files.writeString(folder.resolve("CV.pdf"), "1").toFile();
        File letter = Files.writeString(folder.resolve("Letter.docx"), "2").toFile();
        File directory = Files.createDirectory(folder.resolve("Folder")).toFile();
        JComponent card = card();
        check("text is refused", !get(() -> card.getTransferHandler()
                .canImport(new TransferSupport(card, new StringSelection("x")))));
        check("files are accepted", drop(card, resume, letter));
        JList<?> files = named(JList.class, "Attachments");
        checkEventually("both files are attached", () -> files.getModel().getSize() == 2);
        check("the originals are kept", resume.exists() && letter.exists() && store.attachments(saved("Role")).size() == 2);
        everyPartAcceptsDrops("with files");
        picture("dropped");
        var problem = open(() -> drop(card, resume, directory));
        picture(problem, "problem");
        click(problem, "OK");
        checkEqual("a duplicate and a folder are reported and skipped", 2, files.getModel().getSize());
        click("Dark theme");
        everyPartAcceptsDrops("dark");
    }

    private static boolean drop(JComponent target, File... files) throws Exception {
        return get(() -> target.getTransferHandler()
                .importData(new TransferSupport(target, new DroppedFiles(List.of(files)))));
    }

    private JComponent card() throws Exception {
        return (JComponent) receiver(notes());
    }

    /** The component that would receive a drop, as Swing finds it. */
    private static Component receiver(Component component) {
        while (component != null && (component.getDropTarget() == null || !component.getDropTarget().isActive())) {
            component = component.getParent();
        }
        return component;
    }

    private void everyPartAcceptsDrops(String state) throws Exception {
        JComponent card = card();
        List<Component> parts = all(card, Component.class);
        check("every part of the details accepts drops, " + state, card.getTransferHandler() != null
                && get(() -> parts.stream().filter(Component::isShowing).allMatch(part -> receiver(part) == card)));
    }
}
