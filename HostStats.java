package com.darwinsys.hoststats;

import java.awt.*;
import java.awt.FontMetrics;
import java.awt.event.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;

/**
 * hoststats: shows which hosts answer "ping -c 1".
 *
 * Config file (~/.hoststats):
 *     # comment
 *     interval=60          (seconds, optional)
 *     localhost
 *     router.lan
 */
public class HostStats {
    private static final int DEFAULT_INTERVAL = 60;
    private static final int PING_TIMEOUT = 10; // seconds

    private record Config(int interval, List<String> hosts) {}

    /** A checkbox-shaped icon: green with a tick, red with a cross, or gray. */
    private static class StatusIcon implements Icon {
        private final Boolean up; // null = not checked yet

        StatusIcon(Boolean up) { this.up = up; }

        @Override public int getIconWidth()  { return 16; }
        @Override public int getIconHeight() { return 16; }

        @Override public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                                RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(up == null ? Color.LIGHT_GRAY
                        : up ? new Color(0x2E9E44) : new Color(0xD32F2F));
            g2.fillRoundRect(x, y, 16, 16, 4, 4);
            g2.setColor(Color.WHITE);
            g2.setStroke(new BasicStroke(2.2f));
            if (Boolean.TRUE.equals(up)) {
                g2.drawLine(x + 3, y + 8, x + 6, y + 11);
                g2.drawLine(x + 6, y + 11, x + 12, y + 4);
            } else if (Boolean.FALSE.equals(up)) {
                g2.drawLine(x + 4, y + 4, x + 11, y + 11);
                g2.drawLine(x + 11, y + 4, x + 4, y + 11);
            }
            g2.dispose();
        }
    }

    private static Config readConfig(Path file) throws IOException {
        int interval = DEFAULT_INTERVAL;
        List<String> hosts = new ArrayList<>();
        for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String line = raw.replaceFirst("#.*", "").trim();
            if (line.isEmpty()) continue;
            if (line.matches("interval\\s*=.*")) {
                String value = line.substring(line.indexOf('=') + 1).trim();
                try {
                    interval = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    throw new IOException("Bad interval: " + value);
                }
                if (interval < 1) throw new IOException("Interval must be at least 1");
            } else if (line.startsWith("-") || line.matches(".*\\s.*")) {
                // a leading '-' would be taken by ping as an option
                throw new IOException("Bad host name: " + line);
            } else {
                hosts.add(line);
            }
        }
        if (hosts.isEmpty()) throw new IOException("No hosts listed in " + file);
        return new Config(interval, hosts);
    }

    private static boolean ping(String host) {
        Process p = null;
        try {
            p = new ProcessBuilder("ping", "-c", "1", host)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            return p.waitFor(PING_TIMEOUT, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException e) {
            System.err.println("hoststats: cannot run ping: " + e.getMessage());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            if (p != null) p.destroy();
        }
    }

    private static void createAndShow(Config config) {
        JFrame frame = new JFrame("hoststats");
        JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        list.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));

        ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(
                Math.min(config.hosts().size(), 32), r -> {
                    Thread t = new Thread(r, "ping");
                    t.setDaemon(true);
                    return t;
                });

        JLabel footer = new JLabel("Checking every " + config.interval() + " s");
        footer.setBorder(BorderFactory.createEmptyBorder(4, 12, 6, 12));
        DateTimeFormatter clock = DateTimeFormatter.ofPattern("HH:mm:ss");

        // Used to find longest text so we can fit the main frame
        FontMetrics fm = list.getFontMetrics(list.getFont());

        int width = 0;
        for (String host : config.hosts()) {
            // Host name on the left of the box; clicks are ignored.
            JCheckBox box = new JCheckBox(host) {
                @Override protected void processMouseEvent(MouseEvent e) {}
                @Override protected void processKeyEvent(KeyEvent e) {}
            };
            box.setHorizontalTextPosition(SwingConstants.LEFT);
            box.setIconTextGap(12);
            box.setFocusable(false);
            box.setIcon(new StatusIcon(null));
            box.setToolTipText("Not checked yet");
            box.setAlignmentX(Component.RIGHT_ALIGNMENT);
            list.add(box);

		    // Use FontMetrics to get the width of the hostname.
		    int advance = fm.stringWidth(host);
            width = Math.max(width, advance);

            // Fixed delay: a slow ping never overlaps the next one for this host.
            scheduler.scheduleWithFixedDelay(() -> {
                boolean up = ping(host);
                SwingUtilities.invokeLater(() -> {
                    String now = LocalTime.now().format(clock);
                    box.setIcon(new StatusIcon(up));
                    box.setSelected(up);
                    box.setToolTipText((up ? "Up" : "No response") + " at " + now);
                    footer.setText(now + "/" + config.interval());
                });
            }, 0, config.interval(), TimeUnit.SECONDS);
        }

        JPanel top = new JPanel(new BorderLayout());
        top.add(list, BorderLayout.NORTH); // keeps rows packed at the top

        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.add(new JScrollPane(top), BorderLayout.CENTER);
        frame.add(footer, BorderLayout.SOUTH);
        frame.pack();
        Dimension size = frame.getSize();
		// XXX minHeight and (minWidth) should be based on font metrics.
		int minHeight = 40 * config.hosts().size();
        frame.setSize(Math.max(size.width, width), Math.min(minHeight, 700));
        frame.setLocationByPlatform(true);
        frame.setVisible(true);
    }

    public static void main(String[] args) {
        Path file = Paths.get(System.getProperty("user.home"), ".hoststats");
        SwingUtilities.invokeLater(() -> {
            try {
                createAndShow(readConfig(file));
            } catch (IOException e) {
                String msg = e instanceof NoSuchFileException
                        ? "Config file not found: " + file + "\nAdd one host name per line."
                        : e.getMessage();
                System.err.println("hoststat: " + msg);
                JOptionPane.showMessageDialog(null, msg, "hoststat", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }
}
