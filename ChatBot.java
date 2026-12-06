import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CodeBot - an FAQ chatbot for the CodeAlpha Java internship.
 *
 * How it works:
 *  1. Every message goes through a small NLP pipeline:
 *     lowercase -> remove punctuation -> tokenize -> drop stop words -> light stemming.
 *  2. The cleaned tokens are converted into TF-IDF vectors.
 *  3. The user's message is compared with every known question using cosine similarity.
 *     The best match above a threshold wins; otherwise a fallback reply is used.
 *  4. A few rule-based patterns (like "my name is ...") sit on top of the ML-style matching.
 *
 * Run the GUI:      java ChatBot
 * Run in terminal:  java ChatBot console
 */
public class ChatBot {

    // =====================================================================
    //  NLP: text preprocessing
    // =====================================================================
    static class TextProcessor {

        private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
                "a", "an", "the", "is", "are", "am", "was", "to", "of", "in", "on", "at",
                "for", "and", "or", "do", "does", "did", "can", "could", "i", "me", "my",
                "it", "its", "this", "that", "there", "be", "will", "would", "please",
                "tell", "so", "with", "about", "what", "which", "s"));

        /** Converts raw text into a list of cleaned, stemmed tokens. */
        List<String> process(String text) {
            String cleaned = text.toLowerCase()
                    .replace("'", "")               // "today's" -> "todays"
                    .replaceAll("[^a-z0-9]+", " ")  // remove punctuation
                    .trim();

            List<String> tokens = new ArrayList<>();
            if (cleaned.isEmpty()) return tokens;

            for (String word : cleaned.split("\\s+")) {
                if (!STOP_WORDS.contains(word)) {
                    tokens.add(stem(word));
                }
            }
            return tokens;
        }

        /**
         * A very small suffix stripper so that "tasks", "task", "completed" and
         * "complete" end up as the same token. It is not a full Porter stemmer,
         * but it is enough for a focused FAQ bot.
         */
        private String stem(String w) {
            if (w.length() <= 3) return w;

            if (w.endsWith("ing") && w.length() > 5)      w = w.substring(0, w.length() - 3);
            else if (w.endsWith("ed") && w.length() > 4)  w = w.substring(0, w.length() - 2);
            else if (w.endsWith("ly") && w.length() > 4)  w = w.substring(0, w.length() - 2);
            else if (w.endsWith("es") && w.length() > 4)  w = w.substring(0, w.length() - 2);
            else if (w.endsWith("s") && !w.endsWith("ss")) w = w.substring(0, w.length() - 1);

            if (w.endsWith("e") && w.length() > 3) w = w.substring(0, w.length() - 1);
            return w;
        }
    }

    // =====================================================================
    //  Knowledge base entry
    // =====================================================================
    static class FaqEntry {
        final String intent;
        final List<String> questions;
        final String answer;

        FaqEntry(String intent, List<String> questions, String answer) {
            this.intent = intent;
            this.questions = questions;
            this.answer = answer;
        }
    }

    /** What the engine hands back to the user interface. */
    record Reply(String text, String intent) { }

    // =====================================================================
    //  Chat engine: knowledge base + TF-IDF matching
    // =====================================================================
    static class ChatEngine {

        // Minimum cosine similarity needed to trust a match.
        private static final double MATCH_THRESHOLD = 0.40;
        // Below the threshold but above this value we offer a "did you mean" hint.
        private static final double SUGGEST_THRESHOLD = 0.20;

        private static final Pattern NAME_PATTERN =
                Pattern.compile("(?:my name is|call me)\\s+([a-zA-Z]+)", Pattern.CASE_INSENSITIVE);

        private final TextProcessor processor = new TextProcessor();
        private final List<FaqEntry> entries = new ArrayList<>();

        // One TF-IDF vector per example question, plus a pointer to the entry it belongs to.
        private final List<Map<String, Double>> questionVectors = new ArrayList<>();
        private final List<Integer> vectorOwner = new ArrayList<>();
        private final List<String> vectorText = new ArrayList<>();
        private final Map<String, Double> idf = new HashMap<>();

        private String userName = null;

        ChatEngine() {
            loadKnowledge();
            train();
        }

        // ---------- knowledge base ----------
        private void add(String intent, String answer, String... questions) {
            entries.add(new FaqEntry(intent, Arrays.asList(questions), answer));
        }

        private void loadKnowledge() {
            // ----- small talk -----
            add("greeting",
                    "Hello{name}! I'm CodeBot. Ask me anything about the CodeAlpha Java internship.",
                    "hi", "hello", "hey", "hii", "good morning", "good afternoon", "good evening");

            add("how_are_you",
                    "I'm doing great, thanks for asking! How can I help you with your internship today?",
                    "how are you", "how are you doing", "how is it going", "how do you do");

            add("identity",
                    "I'm CodeBot, a Java chatbot built for the CodeAlpha internship. I use basic NLP and "
                            + "TF-IDF matching to answer frequently asked questions.",
                    "who are you", "what is your name", "tell me about yourself", "are you a bot",
                    "are you a robot");

            add("help",
                    "I can answer questions about:\n"
                            + "- The internship overview and perks\n"
                            + "- The four Java tasks and how many you must finish\n"
                            + "- Certificate, recommendation letter and placement support\n"
                            + "- GitHub, LinkedIn and submission steps\n"
                            + "- Contact details\n"
                            + "Try: \"How many tasks do I need to complete?\"",
                    "help", "what can you do", "what can i ask", "show topics", "show me the menu");

            add("thanks",
                    "You're welcome! Good luck with your tasks.",
                    "thanks", "thank you", "thanks a lot", "thank you so much", "thx");

            add("bye",
                    "Goodbye{name}! Best of luck with your internship.",
                    "bye", "goodbye", "see you later", "see you", "exit", "quit");

            add("time",
                    "It is {time} right now.",
                    "what time is it", "current time", "tell me the time", "time now");

            add("date",
                    "Today is {date}.",
                    "what is todays date", "which day is today", "current date", "today date");

            // ----- internship information -----
            add("overview",
                    "The CodeAlpha Java internship gives hands-on experience in Java development and "
                            + "object-oriented programming. It covers Java fundamentals, data structures, "
                            + "multithreading and file handling, along with frameworks like Spring and Hibernate. "
                            + "Interns work on real-world projects with expert mentorship.",
                    "what is this internship about", "tell me about the java internship",
                    "internship overview", "about codealpha", "what will i learn",
                    "what is codealpha");

            add("perks",
                    "Internship perks:\n"
                            + "- Internship Offer Letter\n"
                            + "- Completion Certificate (QR verified)\n"
                            + "- Unique ID Certificate\n"
                            + "- Letter of Recommendation (based on performance)\n"
                            + "- Job opportunities / placement support\n"
                            + "- Resume building support",
                    "internship perks", "what do i get", "benefits of the internship",
                    "what do interns receive", "what are the perks");

            add("instructions",
                    "Instructions for interns:\n"
                            + "1. Share your internship status on LinkedIn, tagging @CodeAlpha.\n"
                            + "2. Complete the assigned projects within the mentioned time frame.\n"
                            + "3. Upload your source code to GitHub in a repo named CodeAlpha_ProjectName.\n"
                            + "4. Post a video explanation on LinkedIn with the GitHub repo link.\n"
                            + "5. Submit your completed task through the Submission Form.\n"
                            + "6. Complete any 2 or 3 of the 4 tasks.",
                    "what are the instructions for interns", "steps to follow", "internship rules",
                    "what should i do as an intern", "intern instructions");

            // ----- tasks -----
            add("task_list",
                    "The four Java tasks are:\n"
                            + "1. Student Grade Tracker\n"
                            + "2. Stock Trading Platform\n"
                            + "3. Artificial Intelligence Chatbot\n"
                            + "4. Hotel Reservation System",
                    "what tasks are there", "list of tasks", "java task list",
                    "which projects do i have to build", "show all tasks", "available tasks");

            add("task_count",
                    "You must complete a minimum of two or three tasks (any 2 or 3 of the 4). "
                            + "Submitting only one task is considered incomplete and no certificate is issued.",
                    "how many tasks do i need to complete", "minimum tasks required",
                    "can i submit only one task", "completion criteria", "how many projects are required",
                    "is one task enough");

            add("task_grade",
                    "Task 1 - Student Grade Tracker: input and manage student grades, calculate the average, "
                            + "highest and lowest scores, store data in arrays or ArrayLists, and display a "
                            + "summary report. The interface can be console or GUI based.",
                    "student grade tracker", "grade tracker task", "task 1", "task one");

            add("task_stock",
                    "Task 2 - Stock Trading Platform: simulate a basic stock trading environment with market "
                            + "data display and buy/sell operations, track portfolio performance over time, use "
                            + "OOP for stocks, users and transactions, and optionally persist data with file I/O "
                            + "or a database.",
                    "stock trading platform", "stock trading task", "task 2", "task two");

            add("task_chatbot",
                    "Task 3 - AI Chatbot: create a Java chatbot for interactive communication using NLP "
                            + "techniques, with machine learning logic or rule-based answers, trained on frequently "
                            + "asked questions, and a GUI or web interface for real-time chat. That's exactly "
                            + "what you are talking to right now!",
                    "ai chatbot task", "artificial intelligence chatbot", "chatbot task", "task 3",
                    "task three");

            add("task_hotel",
                    "Task 4 - Hotel Reservation System: search, book and manage hotel rooms with categories "
                            + "(Standard, Deluxe, Suite), allow reservations and cancellations, simulate "
                            + "payments, show booking details, and store bookings using OOP with a database or "
                            + "file I/O.",
                    "hotel reservation system", "hotel booking task", "task 4", "task four");

            // ----- certificate and career -----
            add("certificate",
                    "On completing the required tasks you receive a Completion Certificate (QR verified) and "
                            + "a Unique ID Certificate. Remember that at least two tasks must be completed.",
                    "certificate", "how do i get the certificate", "is the certificate verified",
                    "unique id certificate", "qr verified certificate", "completion certificate");

            add("lor",
                    "A Letter of Recommendation is provided based on your performance during the internship.",
                    "letter of recommendation", "recommendation letter", "lor", "will i get a recommendation");

            add("placement",
                    "CodeAlpha offers job opportunities and placement support, along with resume building "
                            + "support, to interns.",
                    "job opportunities", "placement support", "will i get a job", "resume building support",
                    "help with my resume");

            // ----- submission process -----
            add("submission",
                    "A submission form is shared in your WhatsApp group. You must submit your completed task "
                            + "only through that form, and follow the instructions in the form carefully so your "
                            + "submission is accepted.",
                    "how do i submit my task", "submission form", "where is the submission form",
                    "submit project", "how to submit the task", "task submission");

            add("github",
                    "Upload your complete source code to a GitHub repository named CodeAlpha_ProjectName, "
                            + "for example CodeAlpha_HotelReservationSystem.",
                    "github repository name", "how to name my repo", "upload code to github",
                    "repository naming", "github repo", "github");

            add("linkedin",
                    "Share your internship status on LinkedIn tagging @CodeAlpha, and post a video "
                            + "explanation of your project along with the GitHub repository link.",
                    "linkedin post", "share on linkedin", "video explanation", "tag codealpha",
                    "linkedin video", "linkedin");

            add("deadline",
                    "Tasks must be completed within the time frame mentioned by CodeAlpha. The exact dates "
                            + "are not listed in the task document, so please check your WhatsApp group or "
                            + "contact CodeAlpha to confirm.",
                    "what is the deadline", "how much time do i have", "time frame", "last date",
                    "when is the due date");

            add("contact",
                    "You can reach CodeAlpha here:\n"
                            + "- Website: www.codealpha.tech\n"
                            + "- WhatsApp: +91 9336576683\n"
                            + "- Email: services@codealpha.tech or services.codealpha@gmail.com",
                    "contact", "how can i contact codealpha", "email address", "whatsapp number",
                    "website", "phone number", "contact details");
        }

        // ---------- training: build IDF weights and one vector per question ----------
        private void train() {
            List<List<String>> allDocs = new ArrayList<>();

            for (int i = 0; i < entries.size(); i++) {
                for (String q : entries.get(i).questions) {
                    allDocs.add(processor.process(q));
                    vectorOwner.add(i);
                    vectorText.add(q);
                }
            }

            // document frequency for every term
            Map<String, Integer> docFreq = new HashMap<>();
            for (List<String> doc : allDocs) {
                for (String term : new HashSet<>(doc)) {
                    docFreq.merge(term, 1, Integer::sum);
                }
            }

            // smoothed inverse document frequency
            int n = allDocs.size();
            for (Map.Entry<String, Integer> e : docFreq.entrySet()) {
                idf.put(e.getKey(), Math.log((n + 1.0) / (e.getValue() + 1.0)) + 1.0);
            }

            for (List<String> doc : allDocs) {
                questionVectors.add(toVector(doc));
            }
        }

        /** Builds a TF-IDF vector; terms never seen during training are ignored. */
        private Map<String, Double> toVector(List<String> tokens) {
            Map<String, Double> vector = new HashMap<>();
            for (String t : tokens) {
                if (idf.containsKey(t)) {
                    vector.merge(t, 1.0, Double::sum);
                }
            }
            vector.replaceAll((term, tf) -> tf * idf.get(term));
            return vector;
        }

        private double cosine(Map<String, Double> a, Map<String, Double> b) {
            double dot = 0, normA = 0, normB = 0;
            for (Map.Entry<String, Double> e : a.entrySet()) {
                normA += e.getValue() * e.getValue();
                Double other = b.get(e.getKey());
                if (other != null) dot += e.getValue() * other;
            }
            for (double v : b.values()) normB += v * v;
            if (normA == 0 || normB == 0) return 0;
            return dot / Math.sqrt(normA * normB);
        }

        // ---------- public API ----------
        Reply reply(String input) {
            String message = input == null ? "" : input.trim();
            if (message.isEmpty()) {
                return new Reply("Please type a question and I'll do my best to answer it.", "empty");
            }

            // Rule-based step: remember the user's name.
            Matcher m = NAME_PATTERN.matcher(message);
            if (m.find()) {
                String raw = m.group(1);
                userName = raw.substring(0, 1).toUpperCase() + raw.substring(1).toLowerCase();
                return new Reply("Nice to meet you, " + userName + "! How can I help you today?", "name");
            }

            // ML-style step: find the most similar known question.
            Map<String, Double> queryVector = toVector(processor.process(message));

            double bestScore = 0;
            int bestIndex = -1;
            for (int i = 0; i < questionVectors.size(); i++) {
                double score = cosine(queryVector, questionVectors.get(i));
                if (score > bestScore) {
                    bestScore = score;
                    bestIndex = i;
                }
            }

            if (bestIndex >= 0 && bestScore >= MATCH_THRESHOLD) {
                FaqEntry entry = entries.get(vectorOwner.get(bestIndex));
                return new Reply(fillPlaceholders(entry.answer), entry.intent);
            }

            // Fallback reply, with a hint when we are partially sure.
            StringBuilder sb = new StringBuilder("Sorry, I didn't quite get that.");
            if (bestIndex >= 0 && bestScore >= SUGGEST_THRESHOLD) {
                sb.append(" Did you mean: \"").append(vectorText.get(bestIndex)).append("\"?");
            } else {
                sb.append(" You can ask about the tasks, perks, certificate, submission process "
                        + "or contact details. Type \"help\" to see everything I know.");
            }
            return new Reply(sb.toString(), "fallback");
        }

        private String fillPlaceholders(String text) {
            return text
                    .replace("{name}", userName == null ? "" : ", " + userName)
                    .replace("{time}", LocalTime.now().format(DateTimeFormatter.ofPattern("hh:mm a")))
                    .replace("{date}", LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy")));
        }
    }

    // =====================================================================
    //  Swing GUI
    // =====================================================================
    static class ChatWindow extends JFrame {

        private static final Color USER_COLOR = new Color(25, 100, 200);
        private static final Color BOT_COLOR = new Color(20, 130, 70);

        private final ChatEngine engine = new ChatEngine();
        private final JTextPane chatPane = new JTextPane();
        private final JTextField inputField = new JTextField();
        private final JButton sendButton = new JButton("Send");
        private final JLabel statusLabel = new JLabel(" ");

        ChatWindow() {
            super("CodeBot - CodeAlpha Java Internship Assistant");
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            setSize(620, 640);
            setLocationRelativeTo(null);
            setLayout(new BorderLayout(8, 8));

            // Put the cursor in the input box as soon as the window opens.
            addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowOpened(java.awt.event.WindowEvent e) {
                    inputField.requestFocusInWindow();
                }
            });

            add(buildHeader(), BorderLayout.NORTH);
            add(buildChatArea(), BorderLayout.CENTER);
            add(buildInputArea(), BorderLayout.SOUTH);

            appendMessage("CodeBot",
                    "Hi! I'm CodeBot. Ask me about the internship tasks, perks, certificate, "
                            + "submission steps or contact details. Type \"help\" any time.",
                    BOT_COLOR);
        }

        private JComponent buildHeader() {
            JPanel panel = new JPanel(new BorderLayout());
            panel.setBorder(BorderFactory.createEmptyBorder(10, 12, 0, 12));

            JLabel title = new JLabel("CodeBot");
            title.setFont(title.getFont().deriveFont(Font.BOLD, 20f));
            panel.add(title, BorderLayout.NORTH);

            // Quick-question buttons so users can start without typing.
            JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
            String[][] quick = {
                    {"Tasks", "What tasks are there?"},
                    {"Perks", "What are the perks?"},
                    {"Certificate", "How do I get the certificate?"},
                    {"Submission", "How do I submit my task?"},
                    {"Contact", "How can I contact CodeAlpha?"}
            };
            for (String[] q : quick) {
                JButton chip = new JButton(q[0]);
                chip.setFocusable(false);
                chip.addActionListener(e -> sendMessage(q[1]));
                chips.add(chip);
            }
            panel.add(chips, BorderLayout.SOUTH);
            return panel;
        }

        private JComponent buildChatArea() {
            chatPane.setEditable(false);
            // The chat area is read-only, so it should never steal keyboard focus from the input box.
            chatPane.setFocusable(false);
            chatPane.setBackground(Color.WHITE);
            chatPane.setForeground(new Color(30, 30, 30));
            chatPane.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
            chatPane.setMargin(new Insets(8, 8, 8, 8));

            JScrollPane scroll = new JScrollPane(chatPane);
            scroll.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 12));
            return scroll;
        }

        private JComponent buildInputArea() {
            JPanel panel = new JPanel(new BorderLayout(6, 4));
            panel.setBorder(BorderFactory.createEmptyBorder(0, 12, 10, 12));

            statusLabel.setFont(statusLabel.getFont().deriveFont(Font.ITALIC, 12f));

            JPanel row = new JPanel(new BorderLayout(6, 0));
            row.add(inputField, BorderLayout.CENTER);
            row.add(sendButton, BorderLayout.EAST);

            panel.add(statusLabel, BorderLayout.NORTH);
            panel.add(row, BorderLayout.CENTER);

            // Both the Enter key and the Send button submit the message.
            inputField.addActionListener(e -> sendMessage(inputField.getText()));
            sendButton.addActionListener(e -> sendMessage(inputField.getText()));
            return panel;
        }

        private void sendMessage(String raw) {
            final String text = raw.trim();
            if (text.isEmpty()) return;

            appendMessage("You", text, USER_COLOR);
            inputField.setText("");
            setInputEnabled(false);
            statusLabel.setText("CodeBot is typing...");

            // A short delay makes the conversation feel more natural.
            javax.swing.Timer timer = new javax.swing.Timer(500, e -> {
                Reply reply = engine.reply(text);
                statusLabel.setText(" ");
                appendMessage("CodeBot", reply.text(), BOT_COLOR);
                setInputEnabled(true);
                inputField.requestFocusInWindow();
            });
            timer.setRepeats(false);
            timer.start();
        }

        private void setInputEnabled(boolean enabled) {
            inputField.setEnabled(enabled);
            sendButton.setEnabled(enabled);
        }

        /** Adds one chat message: a coloured bold sender label followed by plain text. */
        private void appendMessage(String sender, String text, Color color) {
            StyledDocument doc = chatPane.getStyledDocument();

            SimpleAttributeSet nameStyle = new SimpleAttributeSet();
            StyleConstants.setBold(nameStyle, true);
            StyleConstants.setForeground(nameStyle, color);

            SimpleAttributeSet textStyle = new SimpleAttributeSet();
            StyleConstants.setForeground(textStyle, new Color(30, 30, 30));

            try {
                doc.insertString(doc.getLength(), sender + ": ", nameStyle);
                doc.insertString(doc.getLength(), text + "\n\n", textStyle);
            } catch (BadLocationException ex) {
                ex.printStackTrace();
            }
            chatPane.setCaretPosition(doc.getLength());
        }
    }

    // =====================================================================
    //  Entry point
    // =====================================================================
    public static void main(String[] args) {
        boolean wantsConsole = args.length > 0 && args[0].equalsIgnoreCase("console");

        if (wantsConsole || GraphicsEnvironment.isHeadless()) {
            runConsole();
        } else {
            SwingUtilities.invokeLater(() -> {
                ChatWindow window = new ChatWindow();
                window.setVisible(true);
                // Briefly staying on top makes the OS give this window keyboard focus.
                window.setAlwaysOnTop(true);
                window.toFront();
                window.requestFocus();
                window.setAlwaysOnTop(false);
                window.inputField.requestFocusInWindow();
            });
        }
    }

    private static void runConsole() {
        ChatEngine engine = new ChatEngine();
        System.out.println("CodeBot (console mode). Type 'bye' to quit.");

        // try-with-resources closes the Scanner automatically when the loop ends.
        try (Scanner in = new Scanner(System.in)) {
            while (true) {
                System.out.print("\nYou: ");
                if (!in.hasNextLine()) break;
                Reply reply = engine.reply(in.nextLine());
                System.out.println("CodeBot: " + reply.text());
                if (reply.intent().equals("bye")) break;
            }
        }
    }
}
