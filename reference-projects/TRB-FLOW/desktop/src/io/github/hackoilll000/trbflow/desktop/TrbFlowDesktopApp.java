package io.github.hackoilll000.trbflow.desktop;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.LineBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * TRB Flow Desktop (JARVIS Phone OS v2.0.0) — Cross-platform Windows & Linux local AI console.
 * Zero cloud API keys, zero subscriptions. Supports local GGUF inspection, OpenAI-compatible
 * llama-server / Ollama bridges (http://127.0.0.1:11434/v1), and A2A JSON-RPC 2.0 phone delegation.
 */
public class TrbFlowDesktopApp {

    private static final Color BG = new Color(0x18, 0x1B, 0x20);
    private static final Color CARD = new Color(0x21, 0x26, 0x2E);
    private static final Color CARD_ALT = new Color(0x26, 0x2C, 0x36);
    private static final Color OUTLINE = new Color(0x36, 0x3E, 0x4B);
    private static final Color CYAN = new Color(0x5C, 0xE1, 0xE6);
    private static final Color GREEN = new Color(0x22, 0xC5, 0x5E);
    private static final Color CORAL = new Color(0xE0, 0x52, 0x52);
    private static final Color WHITE = new Color(0xF8, 0xFA, 0xFC);
    private static final Color MUTED = new Color(0x94, 0xA3, 0xB8);

    private final HttpClient http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .build();

    private final JTextArea consoleLog = new JTextArea();
    private final JTextField bridgeUrlField = new JTextField("http://127.0.0.1:11434/v1");
    private final JTextField modelNameField = new JTextField("qwen2.5:3b");
    private final JTextField a2aUrlField = new JTextField("http://127.0.0.1:8765");
    private final JTextField a2aTokenField = new JTextField("local-token");
    private final JTextField goalInput = new JTextField();
    private final JLabel selectedGgufLabel = new JLabel("No .gguf file inspected yet");
    private final DefaultListModel<String> modelsListModel = new DefaultListModel<>();

    public static void main(String[] args) {
        if (args.length > 0 && "--version".equalsIgnoreCase(args[0])) {
            System.out.println("TRB Flow Desktop v2.0.0 (JARVIS Phone OS)");
            return;
        }
        if (args.length > 0 && "--check-gguf".equalsIgnoreCase(args[0]) && args.length > 1) {
            Path p = Path.of(args[1]);
            System.out.println(p + " validGGUF=" + hasGgufMagic(p));
            return;
        }
        SwingUtilities.invokeLater(() -> new TrbFlowDesktopApp().createAndShow());
    }

    private void createAndShow() {
        JFrame frame = new JFrame("TRB Flow Desktop v2.0.0 — JARVIS Offline AI Console");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(1080, 740);
        frame.setMinimumSize(new Dimension(860, 600));
        frame.getContentPane().setBackground(BG);
        frame.setLayout(new BorderLayout(12, 12));

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBackground(BG);
        root.setBorder(new EmptyBorder(14, 14, 14, 14));

        root.add(buildHeader(), BorderLayout.NORTH);
        root.add(buildMainSplit(), BorderLayout.CENTER);
        root.add(buildInputBar(), BorderLayout.SOUTH);

        frame.setContentPane(root);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);

        appendLog("SYS", "TRB Flow Desktop v2.0.0 started on " + System.getProperty("os.name") + " (" + System.getProperty("os.arch") + ").");
        appendLog("SYS", "Zero cloud API keys active. Ready for local llama-server/Ollama or A2A phone control.");
    }

    private JPanel buildHeader() {
        JPanel p = new JPanel(new BorderLayout(10, 6));
        p.setBackground(CARD);
        p.setBorder(BorderFactory.createCompoundBorder(
            new LineBorder(CYAN, 1, true),
            new EmptyBorder(12, 16, 12, 16)
        ));

        JLabel title = new JLabel("TRB Flow Desktop • JARVIS OS v2.0.0");
        title.setForeground(WHITE);
        title.setFont(new Font("SansSerif", Font.BOLD, 20));

        JLabel sub = new JLabel("100% Free Offline GGUF Runner, Local Bridge & A2A Android Agent Controller");
        sub.setForeground(CYAN);
        sub.setFont(new Font("SansSerif", Font.PLAIN, 13));

        JPanel left = new JPanel(new GridLayout(2, 1, 2, 2));
        left.setOpaque(false);
        left.add(title);
        left.add(sub);

        String hw = System.getProperty("os.name") + " " + System.getProperty("os.arch") +
            " • Cores: " + Runtime.getRuntime().availableProcessors();
        JLabel badge = new JLabel(hw);
        badge.setForeground(GREEN);
        badge.setFont(new Font("Monospaced", Font.BOLD, 12));

        p.add(left, BorderLayout.WEST);
        p.add(badge, BorderLayout.EAST);
        return p;
    }

    private JSplitPane buildMainSplit() {
        JPanel leftCol = new JPanel();
        leftCol.setBackground(BG);
        leftCol.setLayout(new BoxLayout(leftCol, BoxLayout.Y_AXIS));

        // Card 1: Local GGUF Manager
        JPanel ggufCard = styledCard("Local GGUF Model Manager");
        selectedGgufLabel.setForeground(MUTED);
        JButton importBtn = styledButton("Inspect / Import .gguf", CYAN, BG);
        importBtn.addActionListener(e -> importGgufDialog(leftCol));

        JList<String> modelList = new JList<>(modelsListModel);
        modelList.setBackground(BG);
        modelList.setForeground(WHITE);
        modelList.setFont(new Font("Monospaced", Font.PLAIN, 12));
        JScrollPane listScroll = new JScrollPane(modelList);
        listScroll.setPreferredSize(new Dimension(320, 110));
        listScroll.setBorder(new LineBorder(OUTLINE));

        ggufCard.add(selectedGgufLabel);
        ggufCard.add(Box.createVerticalStrut(8));
        ggufCard.add(importBtn);
        ggufCard.add(Box.createVerticalStrut(8));
        ggufCard.add(listScroll);

        // Card 2: Local OpenAI Bridge
        JPanel bridgeCard = styledCard("Local Bridge (llama-server / Ollama)");
        styleField(bridgeUrlField);
        styleField(modelNameField);
        JButton probeBtn = styledButton("Probe /models", GREEN, BG);
        probeBtn.addActionListener(e -> probeLocalModels());
        bridgeCard.add(labeledRow("Endpoint:", bridgeUrlField));
        bridgeCard.add(Box.createVerticalStrut(6));
        bridgeCard.add(labeledRow("Model ID:", modelNameField));
        bridgeCard.add(Box.createVerticalStrut(8));
        bridgeCard.add(probeBtn);

        // Card 3: A2A Phone Controller
        JPanel a2aCard = styledCard("Android A2A Controller (JSON-RPC 2.0)");
        styleField(a2aUrlField);
        styleField(a2aTokenField);
        JButton pingA2aBtn = styledButton("Fetch Agent Card", CYAN, BG);
        pingA2aBtn.addActionListener(e -> fetchA2aAgentCard());
        a2aCard.add(labeledRow("Phone A2A:", a2aUrlField));
        a2aCard.add(Box.createVerticalStrut(6));
        a2aCard.add(labeledRow("Token:", a2aTokenField));
        a2aCard.add(Box.createVerticalStrut(8));
        a2aCard.add(pingA2aBtn);

        leftCol.add(ggufCard);
        leftCol.add(Box.createVerticalStrut(10));
        leftCol.add(bridgeCard);
        leftCol.add(Box.createVerticalStrut(10));
        leftCol.add(a2aCard);

        // Right column: Console & Trace
        JPanel rightCard = new JPanel(new BorderLayout(8, 8));
        rightCard.setBackground(CARD);
        rightCard.setBorder(BorderFactory.createCompoundBorder(
            new LineBorder(OUTLINE, 1, true),
            new EmptyBorder(12, 12, 12, 12)
        ));
        JLabel consoleTitle = new JLabel("Execution Console & Local Trace");
        consoleTitle.setForeground(WHITE);
        consoleTitle.setFont(new Font("SansSerif", Font.BOLD, 15));

        consoleLog.setEditable(false);
        consoleLog.setBackground(BG);
        consoleLog.setForeground(WHITE);
        consoleLog.setCaretColor(CYAN);
        consoleLog.setFont(new Font("Monospaced", Font.PLAIN, 13));
        consoleLog.setLineWrap(true);
        consoleLog.setWrapStyleWord(true);
        JScrollPane logScroll = new JScrollPane(consoleLog);
        logScroll.setBorder(new LineBorder(OUTLINE));

        JButton clearBtn = styledButton("Clear Log", CORAL, WHITE);
        clearBtn.addActionListener(e -> consoleLog.setText(""));
        JPanel topRow = new JPanel(new BorderLayout());
        topRow.setOpaque(false);
        topRow.add(consoleTitle, BorderLayout.WEST);
        topRow.add(clearBtn, BorderLayout.EAST);

        rightCard.add(topRow, BorderLayout.NORTH);
        rightCard.add(logScroll, BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftCol, rightCard);
        split.setDividerLocation(390);
        split.setBackground(BG);
        split.setBorder(null);
        return split;
    }

    private JPanel buildInputBar() {
        JPanel bar = new JPanel(new BorderLayout(8, 8));
        bar.setBackground(CARD);
        bar.setBorder(BorderFactory.createCompoundBorder(
            new LineBorder(OUTLINE, 1, true),
            new EmptyBorder(10, 12, 10, 12)
        ));

        styleField(goalInput);
        goalInput.setToolTipText("Enter prompt or Android A2A automation goal");
        goalInput.addActionListener(e -> runLocalInference());

        JButton localRunBtn = styledButton("Run Local LLM", GREEN, BG);
        localRunBtn.addActionListener(e -> runLocalInference());

        JButton a2aSendBtn = styledButton("Delegate to Phone (A2A)", CYAN, BG);
        a2aSendBtn.addActionListener(e -> delegateGoalOverA2a());

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        btns.add(localRunBtn);
        btns.add(a2aSendBtn);

        bar.add(goalInput, BorderLayout.CENTER);
        bar.add(btns, BorderLayout.EAST);
        return bar;
    }

    private void importGgufDialog(Component parent) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("GGUF Model (*.gguf)", "gguf"));
        if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) {
            File f = chooser.getSelectedFile();
            Path path = f.toPath();
            boolean valid = hasGgufMagic(path);
            long mb = Math.max(1, f.length() / (1024L * 1024L));
            if (valid) {
                selectedGgufLabel.setText(f.getName() + " (" + mb + " MB • Valid GGUF)");
                selectedGgufLabel.setForeground(GREEN);
                modelsListModel.addElement(f.getName() + " [" + mb + " MB] -> " + f.getAbsolutePath());
                appendLog("GGUF", "Verified GGUF header for " + f.getAbsolutePath() + " (" + mb + " MB).");
            } else {
                selectedGgufLabel.setText("Invalid GGUF magic header: " + f.getName());
                selectedGgufLabel.setForeground(CORAL);
                appendLog("ERROR", "Rejected " + f.getName() + ": missing 4-byte 'GGUF' magic header.");
            }
        }
    }

    private void probeLocalModels() {
        String base = bridgeUrlField.getText().trim().replaceAll("/+$", "");
        appendLog("BRIDGE", "Probing " + base + "/models ...");
        new Thread(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(base + "/models"))
                    .header("Authorization", "Bearer local-free")
                    .timeout(Duration.ofSeconds(6))
                    .GET()
                    .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                appendLog("BRIDGE", "HTTP " + resp.statusCode() + ": " + resp.body());
            } catch (Exception ex) {
                appendLog("BRIDGE", "Offline/unreachable (" + ex.getMessage() + "). Start llama-server or Ollama on " + base + ".");
            }
        }).start();
    }

    private void runLocalInference() {
        String prompt = goalInput.getText().trim();
        if (prompt.isEmpty()) return;
        goalInput.setText("");
        appendLog("USER", prompt);

        // Built-in offline command router check first
        if (prompt.toLowerCase().startsWith("save note:")) {
            try {
                Path notesDir = Path.of(System.getProperty("user.home"), "Documents", "TRB-Flow");
                Files.createDirectories(notesDir);
                Path out = notesDir.resolve("note_" + System.currentTimeMillis() + ".txt");
                Files.writeString(out, prompt.substring("save note:".length()).trim());
                appendLog("ROUTER", "Saved offline desktop note -> " + out);
                return;
            } catch (IOException ex) {
                appendLog("ERROR", "Failed saving note: " + ex.getMessage());
            }
        }

        String base = bridgeUrlField.getText().trim().replaceAll("/+$", "");
        String model = modelNameField.getText().trim();
        new Thread(() -> {
            try {
                String escapedPrompt = escapeJson(prompt);
                String body = "{\"model\":\"" + escapeJson(model) + "\",\"messages\":[{\"role\":\"user\",\"content\":\"" + escapedPrompt + "\"}],\"temperature\":0.2}";
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(base + "/chat/completions"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer local-free")
                    .timeout(Duration.ofSeconds(30))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                appendLog("LOCAL LLM", "HTTP " + resp.statusCode() + " -> " + resp.body());
            } catch (Exception ex) {
                appendLog("OFFLINE ROUTER", "Local bridge unavailable (" + ex.getMessage() + "). Use 'save note: ...' offline or start llama-server.");
            }
        }).start();
    }

    private void fetchA2aAgentCard() {
        String base = a2aUrlField.getText().trim().replaceAll("/+$", "");
        appendLog("A2A", "Fetching " + base + "/.well-known/agent.json ...");
        new Thread(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(base + "/.well-known/agent.json"))
                    .timeout(Duration.ofSeconds(6))
                    .GET()
                    .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                appendLog("A2A CARD", resp.body());
            } catch (Exception ex) {
                appendLog("A2A", "Phone A2A unreachable (" + ex.getMessage() + "). Enable A2A Server in JARVIS Phone OS Settings.");
            }
        }).start();
    }

    private void delegateGoalOverA2a() {
        String goal = goalInput.getText().trim();
        if (goal.isEmpty()) return;
        goalInput.setText("");
        String base = a2aUrlField.getText().trim().replaceAll("/+$", "");
        String token = a2aTokenField.getText().trim();
        appendLog("A2A SEND", "Delegating to phone: " + goal);
        new Thread(() -> {
            try {
                String payload = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tasks/send\",\"params\":{\"mode\":\"pro\",\"goal\":\"" + escapeJson(goal) + "\"}}";
                HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(base + "/a2a"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + token)
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                appendLog("A2A RESP", resp.body());
            } catch (Exception ex) {
                appendLog("A2A ERROR", ex.getMessage());
            }
        }).start();
    }

    public static boolean hasGgufMagic(Path path) {
        try (InputStream is = Files.newInputStream(path)) {
            byte[] buf = is.readNBytes(4);
            return buf.length == 4 && new String(buf, StandardCharsets.US_ASCII).equals("GGUF");
        } catch (IOException e) {
            return false;
        }
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    private void appendLog(String tag, String msg) {
        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        SwingUtilities.invokeLater(() -> {
            consoleLog.append("[" + ts + "] [" + tag + "] " + msg + "\n");
            consoleLog.setCaretPosition(consoleLog.getDocument().getLength());
        });
    }

    private JPanel styledCard(String title) {
        JPanel card = new JPanel();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBackground(CARD);
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setBorder(BorderFactory.createCompoundBorder(
            new LineBorder(OUTLINE, 1, true),
            new EmptyBorder(10, 12, 10, 12)
        ));
        JLabel lbl = new JLabel(title);
        lbl.setForeground(WHITE);
        lbl.setFont(new Font("SansSerif", Font.BOLD, 14));
        lbl.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(lbl);
        card.add(Box.createVerticalStrut(8));
        return card;
    }

    private JPanel labeledRow(String label, JTextField field) {
        JPanel row = new JPanel(new BorderLayout(6, 0));
        row.setOpaque(false);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        JLabel lbl = new JLabel(label);
        lbl.setForeground(MUTED);
        lbl.setPreferredSize(new Dimension(80, 26));
        row.add(lbl, BorderLayout.WEST);
        row.add(field, BorderLayout.CENTER);
        return row;
    }

    private void styleField(JTextField field) {
        field.setBackground(CARD_ALT);
        field.setForeground(WHITE);
        field.setCaretColor(CYAN);
        field.setBorder(BorderFactory.createCompoundBorder(
            new LineBorder(OUTLINE, 1),
            new EmptyBorder(4, 8, 4, 8)
        ));
    }

    private JButton styledButton(String text, Color bg, Color fg) {
        JButton b = new JButton(text);
        b.setBackground(bg);
        b.setForeground(fg);
        b.setFocusPainted(false);
        b.setFont(new Font("SansSerif", Font.BOLD, 12));
        b.setBorder(new EmptyBorder(7, 14, 7, 14));
        return b;
    }
}
