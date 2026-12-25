// PeerConnect - Computer Networks I (10636454), An-Najah National University
// Group: Farah Jaber (12324311) and Tala Jaber (12324406)
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import javax.swing.text.PlainDocument;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.net.InetAddress;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;


public class ClientGUI implements ClientConnection.Listener {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_BUBBLES = 100;           // kept per conversation (spec: at least 50)
    private static final int TCP_TIMEOUT_MS = 5000;
    private static final Color BG = new Color(0xF4F6FA), PANEL = Color.WHITE, ACCENT = new Color(0x2F6FED);
    private static final Color OUT = new Color(0xDCE8FF), IN = new Color(0xEDEEF2), OKC = new Color(0x1B8A3A), BAD = new Color(0xC62828);
    private static final Color UDP_C = new Color(0x00897B), TCP_C = new Color(0x7B3FE4);

    private static class Peer { String name, ip, status; int port; }
    private static class Conversation { final String peer; final JPanel column = new JPanel(); int unread; Conversation(String p) { peer = p;
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS)); column.setBackground(PANEL); column.setBorder(new EmptyBorder(8, 8, 8, 8)); } }
    private static class Contact { String name, status; int unread; }

    private final Map<String, Peer> directory = new LinkedHashMap<>();
    private final Map<String, Conversation> conversations = new LinkedHashMap<>();
    private final Map<String, Bubble> pendingTcp = new HashMap<>();
    private ClientConnection connection;
    private volatile boolean loggedIn;
    private String me, lastUser, serverIpUsed;
    private String selectedPeer;
    private boolean updatingUi;

    // ---- widgets ----
    private JFrame frame;
    private JTextField serverField, portField, userField, searchField;
    private JPasswordField passField;
    private JButton loginButton, newConvButton, refreshButton, sendButton, clearLogButton;
    private JLabel loginError, peerName, peerStatus, counterLabel;
    private JComboBox<String> presenceBox, transportBox;
    private DefaultListModel<Contact> contactsModel;
    private JList<Contact> contactsList;
    private JScrollPane chatScroll;
    private JTextArea composeArea, logArea;
    private JLabel udpPortValue, peerEndpointValue, tcpStateValue, udpStateValue, lastTransportValue;
    private JCheckBox lossBox;


    public void show() {
        frame = new JFrame("PeerConnect Client");
        frame.setSize(1220, 740);
        frame.setMinimumSize(new Dimension(1000, 600));
        frame.setLocationByPlatform(true);
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) {
                ClientConnection current = connection;
                frame.dispose();
                if (current != null) {
                    if (allDisposed()) current.logout(() -> System.exit(0));
                    else current.logout();
                } else if (allDisposed()) {
                    System.exit(0);
                }
            }
        });
        frame.setLayout(new BorderLayout());
        frame.getContentPane().setBackground(BG);
        frame.add(buildLeft(), BorderLayout.WEST);
        frame.add(buildCenter(), BorderLayout.CENTER);
        frame.add(buildRight(), BorderLayout.EAST);
        refreshState();
        frame.setVisible(true);
    }

    private static boolean allDisposed() {
        for (Frame f : Frame.getFrames()) if (f.isDisplayable()) return false;
        return true;
    }

    private static JLabel title(String text) {
        JLabel l = new JLabel(text.toUpperCase());
        l.setFont(l.getFont().deriveFont(Font.BOLD, 11f));
        l.setForeground(new Color(0x6B7280));
        l.setBorder(new EmptyBorder(8, 0, 4, 0));
        l.setAlignmentX(0);
        return l;
    }

    private static JPanel vbox(int width) {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBackground(PANEL);
        p.setBorder(new EmptyBorder(10, 12, 10, 12));
        p.setPreferredSize(new Dimension(width, 0));
        return p;
    }

    private static JPanel row(String label, JComponent field) {
        JPanel r = new JPanel(new BorderLayout(6, 0));
        r.setOpaque(false);
        JLabel l = new JLabel(label);
        l.setPreferredSize(new Dimension(62, 24));
        r.add(l, BorderLayout.WEST);
        r.add(field, BorderLayout.CENTER);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        r.setAlignmentX(0);
        return r;
    }

    private JPanel buildLeft() {
        JPanel p = vbox(330);
        p.add(title("Identity"));
        serverField = new JTextField("127.0.0.1");
        portField = new JTextField("5000");
        userField = new JTextField();
        passField = new JPasswordField();
        p.add(row("Server", serverField));
        p.add(Box.createVerticalStrut(3));
        p.add(row("Port", portField));
        p.add(Box.createVerticalStrut(3));
        p.add(row("User", userField));
        p.add(Box.createVerticalStrut(3));
        p.add(row("Password", passField));
        p.add(Box.createVerticalStrut(6));
        loginButton = new JButton("Login");
        loginButton.setAlignmentX(0);
        loginButton.addActionListener(e -> { if (loggedIn) logout(); else login(); });
        passField.addActionListener(e -> { if (!loggedIn) login(); });
        p.add(loginButton);
        loginError = new JLabel(" ");
        loginError.setForeground(BAD);
        loginError.setAlignmentX(0);
        loginError.setBorder(new EmptyBorder(4, 0, 0, 0));
        p.add(loginError);
        presenceBox = new JComboBox<>(new String[]{"Online", "Busy", "Away"});
        presenceBox.addActionListener(e -> {
            if (!updatingUi && loggedIn) connection.sendTcp(Protocol.message("STATUS", "status", (String) presenceBox.getSelectedItem()));
        });
        p.add(row("Status", presenceBox));

        p.add(title("Contacts"));
        searchField = new JTextField();
        searchField.putClientProperty("JTextField.placeholderText", "Search online users");
        searchField.setToolTipText("Search users");
        searchField.getDocument().addDocumentListener(new SimpleDocListener(this::rebuildContacts));
        searchField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        searchField.setAlignmentX(0);
        p.add(searchField);
        p.add(Box.createVerticalStrut(6));

        contactsModel = new DefaultListModel<>();
        contactsList = new JList<>(contactsModel);
        contactsList.setCellRenderer(new ContactRenderer());
        contactsList.setFixedCellHeight(40);
        contactsList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingUi) {
                Contact c = contactsList.getSelectedValue();
                if (c != null) selectPeer(c.name);
            }
        });
        JScrollPane sp = new JScrollPane(contactsList);
        sp.setAlignmentX(0);
        p.add(sp);
        p.add(Box.createVerticalStrut(6));
        JPanel buttons = new JPanel(new GridLayout(1, 2, 6, 0));
        buttons.setOpaque(false);
        newConvButton = new JButton("New conversation");
        refreshButton = new JButton("Refresh users");
        buttons.add(newConvButton);
        buttons.add(refreshButton);
        buttons.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));
        buttons.setAlignmentX(0);
        p.add(buttons);
        newConvButton.addActionListener(e -> {
            String name = JOptionPane.showInputDialog(frame, "Username to start a conversation with:");
            if (name != null && !name.isBlank()) openConversation(name.trim());
        });
        refreshButton.addActionListener(e -> { if (loggedIn) { connection.sendTcp("USERS"); log("Requested user list"); } });
        return p;
    }

    private JPanel buildCenter() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBackground(BG);
        p.setBorder(new EmptyBorder(0, 1, 0, 1));

        JPanel header = new JPanel(new GridLayout(2, 1));
        header.setBackground(PANEL);
        header.setBorder(new EmptyBorder(10, 14, 8, 14));
        peerName = new JLabel("No conversation selected");
        peerName.setFont(peerName.getFont().deriveFont(Font.BOLD, 16f));
        peerStatus = new JLabel("Pick a contact on the left");
        peerStatus.setForeground(Color.GRAY);
        header.add(peerName);
        header.add(peerStatus);
        p.add(header, BorderLayout.NORTH);

        chatScroll = new JScrollPane();
        chatScroll.setBorder(BorderFactory.createMatteBorder(1, 0, 1, 0, new Color(0xDDDDDD)));
        chatScroll.getVerticalScrollBar().setUnitIncrement(16);
        p.add(chatScroll, BorderLayout.CENTER);

        composeArea = new JTextArea(3, 20);
        composeArea.setLineWrap(true);
        composeArea.setWrapStyleWord(true);
        composeArea.setFont(composeArea.getFont().deriveFont(14f));
        composeArea.setDocument(new PlainDocument() {
            { setDocumentFilter(new DocumentFilter() { // hard limit: 1,000 characters
                @Override public void insertString(FilterBypass fb, int off, String s, AttributeSet a) throws BadLocationException {
                    replace(fb, off, 0, s, a);
                }
                @Override public void replace(FilterBypass fb, int off, int len, String s, AttributeSet a) throws BadLocationException {
                    if (s == null) s = "";
                    String current = fb.getDocument().getText(0, fb.getDocument().getLength());
                    String remaining = current.substring(0, off) + current.substring(off + len);
                    int room = Protocol.MAX_TEXT - remaining.codePointCount(0, remaining.length());
                    if (room <= 0) { Toolkit.getDefaultToolkit().beep(); return; }
                    int incoming = s.codePointCount(0, s.length());
                    if (incoming > room) s = s.substring(0, s.offsetByCodePoints(0, room));
                    super.replace(fb, off, len, s, a);
                }
            }); }
        });
        composeArea.getDocument().addDocumentListener(new SimpleDocListener(() -> {
            String currentText = composeArea.getText();
            counterLabel.setText(currentText.codePointCount(0, currentText.length()) + " / " + Protocol.MAX_TEXT);
            refreshState();
        }));
        composeArea.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    if (e.isShiftDown()) composeArea.append("\n");
                    else { e.consume(); if (sendButton.isEnabled()) sendMessage(); }
                }
            }
        });
        sendButton = new JButton("Send");
        sendButton.setBackground(ACCENT);
        sendButton.setForeground(Color.WHITE);
        sendButton.addActionListener(e -> sendMessage());
        counterLabel = new JLabel("0 / " + Protocol.MAX_TEXT);
        counterLabel.setForeground(Color.GRAY);
        JPanel side = new JPanel(new BorderLayout(0, 4));
        side.setOpaque(false);
        side.add(sendButton, BorderLayout.CENTER);
        side.add(counterLabel, BorderLayout.SOUTH);
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.setBackground(PANEL);
        bottom.setBorder(new EmptyBorder(8, 12, 8, 12));
        bottom.add(new JScrollPane(composeArea), BorderLayout.CENTER);
        bottom.add(side, BorderLayout.EAST);
        p.add(bottom, BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildRight() {
        JPanel p = vbox(300);
        p.add(title("Network & diagnostics"));
        udpPortValue = value();
        peerEndpointValue = value();
        tcpStateValue = value();
        udpStateValue = value();
        lastTransportValue = value();
        p.add(kv("Local UDP port", udpPortValue));
        p.add(kv("Selected peer IP:port", peerEndpointValue));
        p.add(kv("TCP connection", tcpStateValue));
        p.add(kv("UDP listening", udpStateValue));
        p.add(kv("Last transport used", lastTransportValue));
        p.add(title("Transport mode"));
        transportBox = new JComboBox<>(new String[]{"UDP P2P", "TCP via Server"});
        transportBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        transportBox.setAlignmentX(0);
        p.add(transportBox);
        lossBox = new JCheckBox("Simulate UDP loss (disable UDP receiver)");
        lossBox.setOpaque(false);
        lossBox.setAlignmentX(0);
        lossBox.addActionListener(e -> {
            if (connection != null) connection.setUdpReceiving(!lossBox.isSelected());
            log(lossBox.isSelected() ? "UDP receiver DISABLED (incoming datagrams are dropped, no ACKs)" : "UDP receiver enabled");
            refreshState();
        });
        p.add(lossBox);
        p.add(title("Event log"));
        logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        JScrollPane sp = new JScrollPane(logArea);
        sp.setAlignmentX(0);
        p.add(sp);
        p.add(Box.createVerticalStrut(6));
        clearLogButton = new JButton("Clear log");
        clearLogButton.setAlignmentX(0);
        clearLogButton.addActionListener(e -> logArea.setText(""));
        p.add(clearLogButton);
        return p;
    }

    private static JLabel value() {
        JLabel l = new JLabel("-");
        l.setFont(l.getFont().deriveFont(Font.BOLD));
        return l;
    }

    private static JPanel kv(String k, JLabel v) {
        JPanel r = new JPanel(new BorderLayout());
        r.setOpaque(false);
        JLabel kl = new JLabel(k);
        kl.setForeground(Color.GRAY);
        r.add(kl, BorderLayout.WEST);
        r.add(v, BorderLayout.EAST);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
        r.setAlignmentX(0);
        return r;
    }

    private void login() {
        String ip = serverField.getText().trim();
        String user = userField.getText().trim();
        String pass = new String(passField.getPassword());
        int port;
        loginError.setText(" ");
        try {
            if (ip.isEmpty() || !ip.matches("[A-Za-z0-9.\\-]+")) throw new IllegalArgumentException("Invalid server IP / host name");
            try { port = Integer.parseInt(portField.getText().trim()); } catch (NumberFormatException e) { port = -1; }
            if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be a number from 1 to 65535");
            if (user.isEmpty() || pass.isEmpty()) throw new IllegalArgumentException("Enter username and password");
        } catch (IllegalArgumentException e) {
            loginError.setText(e.getMessage());
            log("Login blocked: " + e.getMessage());
            return;
        }
        final int p = port;
        loginButton.setEnabled(false);
        tcpStateValue.setText("Connecting...");
        log("Connecting to " + ip + ":" + p + " ...");
        final ClientConnection conn = new ClientConnection();
        conn.setListener(this);
        conn.setLocalUser(user);
        final boolean receiving = !lossBox.isSelected();     // read Swing state here, on the EDT
        connection = conn;
        serverIpUsed = ip;
        if (lastUser != null && !lastUser.equals(user)) {    // different account: do not show the previous user's chats
            conversations.clear(); selectedPeer = null; chatScroll.setViewportView(null); composeArea.setText("");
        }
        lastUser = user;
        me = user;
        new Thread(() -> {
            try {
                InetAddress.getByName(ip);                 // DNS / format check, off the GUI thread
                conn.connect(ip, p);
                conn.setUdpReceiving(receiving);
                conn.sendTcp(Protocol.message("LOGIN", "user", user, "pass", pass, "udpPort", String.valueOf(conn.getUdpPort())));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    String m = ex instanceof java.net.UnknownHostException ? "Unknown host: " + ip
                            : ex instanceof java.net.SocketTimeoutException ? "Server did not answer (timeout)"
                            : "Cannot reach server: " + ex.getMessage();
                    loginError.setText(m);
                    log(m);
                    connection = null;
                    loginButton.setEnabled(true);
                    refreshState();
                });
            }
        }, "login-thread").start();
    }

    private void logout() {
        ClientConnection c = connection;
        if (c != null) c.logout();
        log("Logged out");
        resetAfterDisconnect(null);
    }

    private void resetAfterDisconnect(String error) {
        loggedIn = false;
        connection = null;
        directory.clear();
        pendingTcp.clear();
        loginError.setText(error == null ? " " : error);
        loginButton.setEnabled(true);
        updatingUi = true;
        presenceBox.setSelectedItem("Online");
        updatingUi = false;
        rebuildContacts();
        refreshState();
    }


    @Override public void onTcpFrame(String command, Map<String, String> d) {
        SwingUtilities.invokeLater(() -> handleFrame(command, d));
    }

    @Override public void onUdpChat(String ip, int port, Map<String, String> d) {
        SwingUtilities.invokeLater(() -> {
            if (!loggedIn || !me.equals(d.get("to"))) { log("Dropped UDP message not addressed to me"); return; }
            String from = d.get("from");
            Bubble b = addBubble(from, false, "UDP", d.get("payload"), "received");
            b.setStatus("received", OKC);
            noteIncoming(from);
            lastTransportValue.setText("UDP (received)");
            log("UDP message " + d.get("id") + " from " + from + " (" + ip + ":" + port + "), ACK sent");
        });
    }

    @Override public void onLog(String text) { SwingUtilities.invokeLater(() -> log(text)); }

    @Override public void onConnectionLost(String reason) {
        SwingUtilities.invokeLater(() -> {
            log("TCP connection lost: " + reason);
            for (Bubble b : pendingTcp.values()) b.setStatus("failed: connection lost", BAD);
            resetAfterDisconnect("Disconnected: " + reason);
        });
    }

    private void handleFrame(String command, Map<String, String> d) {
        switch (command) {
            case "LOGIN_OK":
                loggedIn = true;
                loginButton.setText("Logout");
                loginButton.setEnabled(true);
                loginError.setText(" ");
                log("Logged in as " + me + " (UDP port " + connection.getUdpPort() + ")");
                connection.sendTcp("USERS");
                refreshState();
                break;
            case "USERS": updateDirectory(d.getOrDefault("list", "")); break;
            case "CHAT_TCP": {
                String from = d.get("from");
                if (from == null || d.get("text") == null) return;
                Bubble b = addBubble(from, false, "TCP", d.get("text"), "received");
                b.setStatus("received via server", OKC);
                noteIncoming(from);
                lastTransportValue.setText("TCP via server (received)");
                log("TCP message " + d.get("id") + " from " + from);
                break;
            }
            case "DELIVERED": {
                Bubble b = pendingTcp.remove(d.get("id"));
                if (b != null) b.setStatus("delivered to " + d.get("to") + " (server relayed)", OKC);
                break;
            }
            case "ERROR": {
                String msg = d.getOrDefault("msg", "Server error");
                Bubble b = pendingTcp.remove(d.get("id"));
                if (b != null) { b.setStatus("failed: " + msg, BAD); log("TCP message failed: " + msg); }
                else {
                    log("Server error [" + d.get("code") + "]: " + msg);
                    if (!loggedIn) { // rejected login: show reason, drop the socket
                        loginError.setText(msg);
                        if (connection != null) connection.close();
                        connection = null;
                        loginButton.setEnabled(true);
                        refreshState();
                    }
                }
                break;
            }
            case "ANNOUNCE": {
                String text = d.getOrDefault("text", "");
                log("[SERVER] " + text);
                addBubble("[Server]", false, "TCP", text, "announcement").setStatus("server announcement", ACCENT);
                noteIncoming("[Server]");
                break;
            }
            case "PONG": break;
            case "LOGOUT_OK": break;
            default: log("Unknown frame from server: " + command);
        }
    }


    private void updateDirectory(String list) {
        directory.clear();
        if (!list.isEmpty()) {
            for (String entry : list.split(";")) {
                try {
                    String[] f = entry.split(",", -1);
                    Peer p = new Peer();
                    p.name = Protocol.decode(f[0]);
                    p.ip = Protocol.decode(f[1]);
                    p.port = Integer.parseInt(f[2]);
                    p.status = Protocol.decode(f[3]);
                    // A peer on the server's own PC connects via 127.0.0.1; remote clients must use the server's address instead.
                    if (p.ip.startsWith("127.") && serverIpUsed != null && !serverIpUsed.startsWith("127.") && !serverIpUsed.equals("localhost")) p.ip = serverIpUsed;
                    directory.put(p.name, p);
                } catch (RuntimeException e) { log("Ignored malformed directory entry"); }
            }
        }
        log("User list updated: " + directory.size() + " online");
        rebuildContacts();
        refreshState();
    }

    private void rebuildContacts() {
        updatingUi = true;
        try {
            String filter = searchField == null ? "" : searchField.getText().trim().toLowerCase();
            Map<String, Contact> all = new LinkedHashMap<>();
            for (Peer p : directory.values()) {
                if (p.name.equals(me)) continue;
                Contact c = new Contact();
                c.name = p.name; c.status = p.status;
                all.put(p.name, c);
            }
            for (Conversation cv : conversations.values()) {
                Contact c = all.computeIfAbsent(cv.peer, k -> { Contact n = new Contact(); n.name = k; n.status = cv.peer.startsWith("[") ? "Server" : "Offline"; return n; });
                c.unread = cv.unread;
            }
            contactsModel.clear();
            for (Contact c : all.values()) if (filter.isEmpty() || c.name.toLowerCase().contains(filter)) contactsModel.addElement(c);
            for (int i = 0; i < contactsModel.size(); i++) if (contactsModel.get(i).name.equals(selectedPeer)) contactsList.setSelectedIndex(i);
        } finally { updatingUi = false; }
    }

    private void openConversation(String name) {
        conversation(name);
        rebuildContacts();
        selectPeer(name);
    }

    private Conversation conversation(String peer) {
        return conversations.computeIfAbsent(peer, Conversation::new);
    }

    private void selectPeer(String name) {
        selectedPeer = name;
        Conversation cv = conversation(name);
        cv.unread = 0;
        chatScroll.setViewportView(cv.column);
        scrollToEnd();
        rebuildContacts();
        refreshState();
    }

    private void noteIncoming(String from) {
        Conversation cv = conversation(from);
        if (!from.equals(selectedPeer)) cv.unread++;
        rebuildContacts();
        refreshState();
    }

    private void sendMessage() {
        if (!loggedIn || selectedPeer == null || selectedPeer.startsWith("[")) return;
        String text = composeArea.getText().strip();
        if (text.isEmpty()) return;                                  // empty messages are never sent
        if (text.codePointCount(0, text.length()) > Protocol.MAX_TEXT) { log("Message longer than 1000 characters"); return; }
        final String peer = selectedPeer;
        final boolean udp = transportBox.getSelectedIndex() == 0;
        final String id = connection.nextMessageId(me);
        final ClientConnection conn = connection;
        composeArea.setText("");

        if (!udp) {
            Bubble b = addBubble(peer, true, "TCP", text, "sending...");
            lastTransportValue.setText("TCP via server");
            pendingTcp.put(id, b);
            conn.sendTcp(Protocol.message("CHAT_TCP", "to", peer, "id", id, "text", text));
            b.setStatus("sent to server, waiting for delivery report", Color.GRAY);
            log("TCP message " + id + " -> " + peer);
            javax.swing.Timer t = new javax.swing.Timer(TCP_TIMEOUT_MS, e -> {
                Bubble pending = pendingTcp.remove(id);
                if (pending != null) { pending.setStatus("timeout: no reply from server", BAD); log("TCP message " + id + " timed out"); }
            });
            t.setRepeats(false);
            t.start();
            return;
        }

        Bubble b = addBubble(peer, true, "UDP", text, "sending...");
        lastTransportValue.setText("UDP P2P");
        Peer target = directory.get(peer);
        if (target == null) {
            b.setStatus("failed: " + peer + " is offline / unknown", BAD);
            log("UDP send blocked: " + peer + " is not in the online directory");
            return;
        }
        final String ip = target.ip;
        final int port = target.port;
        final String datagram = Protocol.udp("CHAT_UDP", "text", id, me, peer, text);
        b.setStatus("sent, waiting for ACK (up to 3 tries)", Color.GRAY);
        new Thread(() -> {
            boolean acked = conn.sendUdpReliable(ip, port, datagram, id); // blocking: never on the GUI thread
            SwingUtilities.invokeLater(() -> {
                if (acked) { b.setStatus("ACK received from " + peer, OKC); lastTransportValue.setText("UDP P2P (ACK received)"); }
                else { b.setStatus("failed: no ACK after 3 attempts (timeout)", BAD); lastTransportValue.setText("UDP P2P (failed)"); }
            });
        }, "udp-send").start();
    }


    private class Bubble extends JPanel {
        private static final long serialVersionUID = 1L;
        final JLabel status = new JLabel();
        Bubble(boolean outgoing, String who, String transport, String text) {
            setOpaque(false);
            setLayout(new BorderLayout(0, 2));
            setBorder(new EmptyBorder(7, 10, 7, 10));
            JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            head.setOpaque(false);
            JLabel name = new JLabel((outgoing ? "Me -> " : "") + who + (outgoing ? "" : " -> Me"));
            name.setFont(name.getFont().deriveFont(Font.BOLD, 11f));
            JLabel badge = new JLabel(" " + transport + " ");
            badge.setOpaque(true);
            badge.setForeground(Color.WHITE);
            badge.setBackground(transport.equals("UDP") ? UDP_C : TCP_C);
            badge.setFont(badge.getFont().deriveFont(Font.BOLD, 10f));
            JLabel time = new JLabel(LocalTime.now().format(TIME));
            time.setForeground(Color.GRAY);
            time.setFont(time.getFont().deriveFont(10f));
            head.add(name); head.add(badge); head.add(time);
            JLabel body = new JLabel("<html><body style='width:300px'>" + escape(text) + "</body></html>");
            status.setFont(status.getFont().deriveFont(Font.ITALIC, 10.5f));
            add(head, BorderLayout.NORTH);
            add(body, BorderLayout.CENTER);
            add(status, BorderLayout.SOUTH);
            setBackground(outgoing ? OUT : IN);
        }
        void setStatus(String s, Color c) { status.setText(s); status.setForeground(c); revalidate(); repaint(); }
        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(getBackground());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    private Bubble addBubble(String peer, boolean outgoing, String transport, String text, String status) {
        Conversation cv = conversation(peer);
        Bubble b = new Bubble(outgoing, outgoing ? peer : peer, transport, text);
        b.setStatus(status, Color.GRAY);
        JPanel line = new JPanel(new FlowLayout(outgoing ? FlowLayout.RIGHT : FlowLayout.LEFT, 4, 3));
        line.setOpaque(false);
        line.add(b);
        line.setAlignmentX(0);
        line.setMaximumSize(new Dimension(Integer.MAX_VALUE, line.getPreferredSize().height + 6));
        cv.column.add(line);
        while (cv.column.getComponentCount() > MAX_BUBBLES) cv.column.remove(0); // keep last 100 per conversation
        if (peer.equals(selectedPeer)) { cv.column.revalidate(); scrollToEnd(); }
        return b;
    }

    private void scrollToEnd() {
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
            JScrollBar bar = chatScroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        }));
    }


    private void refreshState() {
        if (frame == null) return;
        boolean peerOk = selectedPeer != null && !selectedPeer.startsWith("[");
        sendButton.setEnabled(loggedIn && peerOk && !composeArea.getText().isBlank());
        composeArea.setEnabled(true);
        loginButton.setText(loggedIn ? "Logout" : "Login");
        for (JComponent c : new JComponent[]{serverField, portField, userField, passField}) c.setEnabled(!loggedIn);
        presenceBox.setEnabled(loggedIn);
        newConvButton.setEnabled(loggedIn);
        refreshButton.setEnabled(loggedIn);
        frame.setTitle("PeerConnect Client" + (loggedIn ? " - " + me : ""));

        tcpStateValue.setText(loggedIn ? "Connected (" + me + ")" : (connection != null && connection.isConnected() ? "Connecting..." : "Disconnected"));
        tcpStateValue.setForeground(loggedIn ? OKC : BAD);
        if (connection != null && connection.isConnected()) {
            udpPortValue.setText(String.valueOf(connection.getUdpPort()));
            boolean on = connection.isUdpReceiving();
            udpStateValue.setText(on ? "Listening" : "DISABLED (loss sim.)");
            udpStateValue.setForeground(on ? OKC : BAD);
        } else {
            udpPortValue.setText("-");
            udpStateValue.setText("Not listening");
            udpStateValue.setForeground(Color.GRAY);
        }
        Peer p = selectedPeer == null ? null : directory.get(selectedPeer);
        peerEndpointValue.setText(p == null ? "-" : p.ip + ":" + p.port);
        if (selectedPeer == null) { peerName.setText("No conversation selected"); peerStatus.setText("Pick a contact on the left"); }
        else {
            peerName.setText(selectedPeer);
            peerStatus.setText(selectedPeer.startsWith("[") ? "Read-only announcements" : p == null ? "Offline / not in directory" : p.status);
        }
    }

    private void log(String text) {
        if (logArea == null) return;
        logArea.append("[" + LocalTime.now().format(TIME) + "] " + text + "\n");
        if (logArea.getLineCount() > 500) { try { logArea.replaceRange("", 0, logArea.getLineEndOffset(100)); } catch (BadLocationException ignored) { } }
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private static class SimpleDocListener implements javax.swing.event.DocumentListener {
        private final Runnable r;
        SimpleDocListener(Runnable r) { this.r = r; }
        public void insertUpdate(javax.swing.event.DocumentEvent e) { r.run(); }
        public void removeUpdate(javax.swing.event.DocumentEvent e) { r.run(); }
        public void changedUpdate(javax.swing.event.DocumentEvent e) { r.run(); }
    }

    private class ContactRenderer extends JPanel implements ListCellRenderer<Contact> {
        private static final long serialVersionUID = 1L;
        private final JLabel name = new JLabel(), state = new JLabel(), badge = new JLabel();
        private Color dot = Color.GRAY;
        ContactRenderer() {
            setLayout(new BorderLayout(8, 0));
            setBorder(new EmptyBorder(4, 26, 4, 8));
            JPanel mid = new JPanel(new GridLayout(2, 1));
            mid.setOpaque(false);
            name.setFont(name.getFont().deriveFont(Font.BOLD));
            state.setFont(state.getFont().deriveFont(10.5f));
            state.setForeground(Color.GRAY);
            mid.add(name); mid.add(state);
            badge.setOpaque(true);
            badge.setForeground(Color.WHITE);
            badge.setBackground(new Color(0xE53935));
            badge.setHorizontalAlignment(SwingConstants.CENTER);
            badge.setPreferredSize(new Dimension(22, 18));
            add(mid, BorderLayout.CENTER);
            add(badge, BorderLayout.EAST);
        }
        public Component getListCellRendererComponent(JList<? extends Contact> l, Contact c, int i, boolean sel, boolean focus) {
            name.setText(c.name);
            state.setText(c.status);
            badge.setText(String.valueOf(c.unread));
            badge.setVisible(c.unread > 0);
            dot = switch (c.status) { case "Online" -> new Color(0x2EAD4B); case "Busy" -> new Color(0xE53935);
                case "Away" -> new Color(0xF5A623); case "Server" -> ACCENT; default -> new Color(0xB0B0B0); };
            setBackground(sel ? new Color(0xDCE8FF) : Color.WHITE);
            return this;
        }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(dot);
            g2.fillOval(8, getHeight() / 2 - 6, 12, 12);
            g2.dispose();
        }
    }


    JFrame frame() { return frame; }
    void fillLogin(String ip, int port, String user, String pass) {
        serverField.setText(ip); portField.setText(String.valueOf(port)); userField.setText(user); passField.setText(pass);
    }
    void clickLogin() { loginButton.doClick(); }
    void pickPeer(String name) { openConversation(name); }
    void setTransport(int index) { transportBox.setSelectedIndex(index); }
    void typeText(String text) { composeArea.setText(text); }
    void clickSend() { if (sendButton.isEnabled()) sendButton.doClick(); }
    void setPresence(String s) { presenceBox.setSelectedItem(s); }
    void setLoss(boolean on) { if (lossBox.isSelected() != on) lossBox.doClick(); }
    boolean isLoggedIn() { return loggedIn; }
    boolean sendEnabled() { return sendButton.isEnabled(); }
    String loginErrorText() { return loginError.getText(); }
    String conversationText(String peer) {
        Conversation cv = conversations.get(peer);
        StringBuilder sb = new StringBuilder();
        if (cv != null) collect(cv.column, sb);
        return sb.toString();
    }
    private static void collect(Container c, StringBuilder sb) {
        for (Component x : c.getComponents()) {
            if (x instanceof JLabel) { String t = ((JLabel) x).getText(); if (t != null) sb.append(t.replaceAll("<[^>]*>", "")).append(' '); }
            if (x instanceof Container) collect((Container) x, sb);
        }
    }
    String logText() { return logArea.getText(); }
    void kill() { if (connection != null) connection.close(); }   // abrupt termination (no LOGOUT)
}
