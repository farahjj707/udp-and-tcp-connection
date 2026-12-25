// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

public class ServerGUI {
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm:ss")
                    .withZone(ZoneId.systemDefault());

    private ServerGUI() {
    }

    static Server lastServer;
    static JFrame lastFrame;
    static JTextField lastPortField;
    static JButton lastToggle;
    static JTextField lastAnnounce;

    public static void show() {
        Server server = new Server();
        lastServer = server;

        JFrame frame = new JFrame("PeerConnect Server");

        JTextField ipField = new JTextField("0.0.0.0", 10);
        JTextField portField = new JTextField("5000", 5);

        JButton toggleButton = new JButton("Start");
        JLabel stateLabel = new JLabel("Stopped");
        JLabel countLabel = new JLabel("Connected: 0");

        DefaultTableModel tableModel = new DefaultTableModel(
                new String[]{"User", "IP", "UDP port", "Status", "Last seen"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTextArea logArea = new JTextArea();
        logArea.setEditable(false);

        JTextField announcementField = new JTextField();
        JButton broadcastButton = new JButton("Broadcast");
        JButton clearButton = new JButton("Clear log");
        lastPortField = portField; lastToggle = toggleButton; lastAnnounce = announcementField;

        server.setLogger(message -> SwingUtilities.invokeLater(() -> {
            logArea.append("[" + TIME.format(Instant.now()) + "] "
                    + message + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        }));

        server.setOnChange(() -> SwingUtilities.invokeLater(() -> {
            tableModel.setRowCount(0);

            for (Session session : server.getOnlineUsers().values()) {
                tableModel.addRow(new Object[]{
                    session.getUsername(),
                    session.getIp(),
                    session.getUdpPort(),
                    session.getStatus(),
                    TIME.format(Instant.ofEpochMilli(session.getLastSeen()))
                });
            }

            countLabel.setText("Connected: " + server.getOnlineCount());
        }));

        new javax.swing.Timer(2000, event -> server.notifyUsersChanged()).start();

        toggleButton.addActionListener(event -> {
            toggleButton.setEnabled(false);
            if (!server.isRunning()) {
                final int requestedPort;
                try {
                    requestedPort = Integer.parseInt(portField.getText().trim());
                    if (requestedPort < 1 || requestedPort > 65535) throw new NumberFormatException();
                } catch (NumberFormatException exception) {
                    stateLabel.setText("Invalid port (1-65535)");
                    toggleButton.setEnabled(true);
                    return;
                }
                final String bindIp = ipField.getText().trim();
                stateLabel.setText("Starting...");
                new Thread(() -> {
                    try {
                        java.net.InetAddress.getByName(bindIp);
                        server.start(bindIp, requestedPort);
                        SwingUtilities.invokeLater(() -> {
                            toggleButton.setText("Stop");
                            toggleButton.setEnabled(true);
                            stateLabel.setText("Listening on " + bindIp + ":" + server.getPort());
                        });
                    } catch (IOException | RuntimeException exception) {
                        SwingUtilities.invokeLater(() -> {
                            stateLabel.setText("Cannot start: " + exception.getMessage());
                            toggleButton.setEnabled(true);
                        });
                    }
                }, "server-start").start();
            } else {
                stateLabel.setText("Stopping...");
                new Thread(() -> {
                    server.stop();
                    SwingUtilities.invokeLater(() -> {
                        toggleButton.setText("Start");
                        toggleButton.setEnabled(true);
                        stateLabel.setText("Stopped");
                    });
                }, "server-stop").start();
            }
        });

        Runnable broadcastAction = () -> {
            String text = announcementField.getText().trim();

            if (!server.isRunning() || text.isEmpty()) {
                return;
            }

            broadcastButton.setEnabled(false);
            announcementField.setEnabled(false);
            new Thread(() -> {
                server.announce(text);
                SwingUtilities.invokeLater(() -> {
                    announcementField.setText("");
                    announcementField.setEnabled(true);
                    broadcastButton.setEnabled(true);
                });
            }, "server-broadcast").start();
        };

        broadcastButton.addActionListener(event -> broadcastAction.run());
        announcementField.addActionListener(event -> broadcastAction.run());

        JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        topPanel.add(new JLabel("Bind IP:"));
        topPanel.add(ipField);
        topPanel.add(new JLabel("Port:"));
        topPanel.add(portField);
        topPanel.add(toggleButton);
        topPanel.add(stateLabel);
        topPanel.add(countLabel);
        topPanel.add(clearButton);
        clearButton.addActionListener(event -> logArea.setText(""));

        JPanel bottomPanel = new JPanel(new BorderLayout(5, 5));
        bottomPanel.add(new JLabel("Announcement: "), BorderLayout.WEST);
        bottomPanel.add(announcementField, BorderLayout.CENTER);
        bottomPanel.add(broadcastButton, BorderLayout.EAST);

        JSplitPane splitPane = new JSplitPane(
                JSplitPane.VERTICAL_SPLIT,
                new JScrollPane(new JTable(tableModel)),
                new JScrollPane(logArea));
        splitPane.setResizeWeight(0.4);

        frame.setLayout(new BorderLayout(5, 5));
        frame.add(topPanel, BorderLayout.NORTH);
        frame.add(splitPane, BorderLayout.CENTER);
        frame.add(bottomPanel, BorderLayout.SOUTH);
        frame.setSize(850, 550);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) {
                new Thread(() -> { server.stop(); System.exit(0); }, "shutdown").start();
            }
        });
        lastFrame = frame;
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }
}
