// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)
import javax.swing.SwingUtilities;

public class ClientMain {
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new ClientGUI().show());
    }
}
