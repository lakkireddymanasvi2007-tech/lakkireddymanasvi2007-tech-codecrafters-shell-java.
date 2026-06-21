import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class Main {

    private static File currentDirectory = new File(System.getProperty("user.dir"));

    private static final Set<String> BUILTINS = new HashSet<>(
            Arrays.asList("echo", "exit", "type", "pwd", "cd", "jobs", "history", "complete"));

    // -------------------------------------------------------------------------
    // Job Management
    // -------------------------------------------------------------------------
    public static class Job {
        public int id;
        public long pid;
        public String command;
        public Process process;
    }

    private static final List<Job> jobsList = new ArrayList<>();

    private static int getSmallestAvailableJobId() {
        int id = 1;
        while (true) {
            boolean used = false;
            for (Job j : jobsList) { if (j.id == id) { used = true; break; } }
            if (!used) return id;
            id++;
        }
    }

    private static void notifyAndReapBackgroundJobs() {
        int n = jobsList.size();
        List<Job> toRemove = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Job job = jobsList.get(i);
            if (!job.process.isAlive()) {
                char marker = (i == n - 1) ? '+' : (i == n - 2) ? '-' : ' ';
                int exitCode = job.process.exitValue();
                String statusStr = (exitCode == 0) ? "Done" : "Exit " + exitCode;
                String spaces = " ".repeat(Math.max(1, 24 - statusStr.length()));
                System.out.println("[" + job.id + "]" + marker + "  " + statusStr + spaces + job.command);
                toRemove.add(job);
            }
        }
        jobsList.removeAll(toRemove);
    }

    // -------------------------------------------------------------------------
    // History
    // -------------------------------------------------------------------------
    private static final List<String> history = new ArrayList<>();

    // -------------------------------------------------------------------------
    // Programmable completion registry: command -> list of completions
    // -------------------------------------------------------------------------
    private static final Map<String, List<String>> completionRegistry = new HashMap<>();

    // -------------------------------------------------------------------------
    // Raw Mode
    // -------------------------------------------------------------------------
    private static void setRawMode(boolean enable) {
        try {
            String cmd = enable ? "stty raw -echo </dev/tty" : "stty -raw echo </dev/tty";
            new ProcessBuilder("sh", "-c", cmd).inheritIO().start().waitFor();
        } catch (Exception e) { /* ignore on non-Unix */ }
    }

    // -------------------------------------------------------------------------
    // Completion helpers
    // -------------------------------------------------------------------------

    /** All completions matching prefix at command position */
    private static List<String> getCommandCompletions(String prefix) {
        TreeSet<String> matches = new TreeSet<>();
        for (String b : BUILTINS) { if (b.startsWith(prefix)) matches.add(b); }
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String dir : pathEnv.split(File.pathSeparator)) {
                File d = new File(dir);
                if (!d.isDirectory()) continue;
                File[] files = d.listFiles();
                if (files == null) continue;
                for (File f : files) {
                    if (f.canExecute() && !f.isDirectory() && f.getName().startsWith(prefix))
                        matches.add(f.getName());
                }
            }
        }
        return new ArrayList<>(matches);
    }

    /** File completions for argument position */
    private static List<String> getFileCompletions(String prefix) {
        TreeSet<String> matches = new TreeSet<>();
        File base;
        String filePrefix;
        int lastSlash = prefix.lastIndexOf('/');
        if (lastSlash >= 0) {
            String dirPart = prefix.substring(0, lastSlash + 1);
            filePrefix = prefix.substring(lastSlash + 1);
            File c = new File(dirPart);
            base = c.isAbsolute() ? c : new File(currentDirectory, dirPart);
        } else {
            base = currentDirectory;
            filePrefix = prefix;
        }
        File[] files = base.listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.getName().startsWith(filePrefix)) continue;
                String comp = (lastSlash >= 0 ? prefix.substring(0, lastSlash + 1) : "") + f.getName();
                if (f.isDirectory()) comp += "/";
                matches.add(comp);
            }
        }
        return new ArrayList<>(matches);
    }

    /** Programmatic completions for a command's argument */
    private static List<String> getProgrammaticCompletions(String command, String prefix) {
        List<String> registered = completionRegistry.get(command);
        if (registered == null) return Collections.emptyList();
        List<String> result = new ArrayList<>();
        for (String c : registered) { if (c.startsWith(prefix)) result.add(c); }
        Collections.sort(result);
        return result;
    }

    /** Longest common prefix */
    private static String longestCommonPrefix(List<String> strs) {
        if (strs.isEmpty()) return "";
        String prefix = strs.get(0);
        for (String s : strs) {
            while (!s.startsWith(prefix)) {
                prefix = prefix.substring(0, prefix.length() - 1);
                if (prefix.isEmpty()) return "";
            }
        }
        return prefix;
    }

    private static void bell() { System.out.print('\007'); System.out.flush(); }

    // -------------------------------------------------------------------------
    // TAB handler
    // -------------------------------------------------------------------------
    private static boolean lastWasBell = false;

    private static void handleTab(StringBuilder buffer) {
        String line = buffer.toString();

        // Parse out words to determine position
        List<String> words = splitWords(line);
        boolean trailingSpace = line.endsWith(" ");

        String currentWord;
        int wordIndex;
        List<String> completions;

        if (words.isEmpty() || (words.size() == 1 && !trailingSpace)) {
            // Completing command name
            currentWord = words.isEmpty() ? "" : words.get(0);
            wordIndex = 0;
            completions = getCommandCompletions(currentWord);
        } else {
            // Completing an argument
            wordIndex = trailingSpace ? words.size() : words.size() - 1;
            currentWord = trailingSpace ? "" : words.get(words.size() - 1);

            String cmdName = words.get(0);
            // Check programmatic completion first
            List<String> prog = getProgrammaticCompletions(cmdName, currentWord);
            if (!prog.isEmpty()) {
                completions = prog;
            } else {
                completions = getFileCompletions(currentWord);
            }
        }

        if (completions.isEmpty()) {
            bell();
            lastWasBell = false;
            return;
        }

        if (completions.size() == 1) {
            // Single match: complete it
            String match = completions.get(0);
            String extension = match.substring(currentWord.length());
            buffer.append(extension);
            System.out.print(extension);
            // Add trailing space for non-directory completions at command/argument position
            if (!match.endsWith("/")) {
                buffer.append(' ');
                System.out.print(' ');
            }
            System.out.flush();
            lastWasBell = false;
        } else {
            // Multiple matches
            String lcp = longestCommonPrefix(completions);
            if (lcp.length() > currentWord.length()) {
                // Can extend to LCP
                String extension = lcp.substring(currentWord.length());
                buffer.append(extension);
                System.out.print(extension);
                System.out.flush();
                lastWasBell = false;
            } else {
                // No extension possible
                if (lastWasBell) {
                    // Second TAB: show all completions
                    System.out.print("\r\n");
                    System.out.print(String.join("  ", completions) + "\r\n");
                    System.out.print("$ " + buffer);
                    System.out.flush();
                    lastWasBell = false;
                } else {
                    bell();
                    lastWasBell = true;
                }
            }
        }
    }

    /** Simple word splitter (doesn't handle quotes, sufficient for completion context) */
    private static List<String> splitWords(String line) {
        List<String> words = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (char c : line.toCharArray()) {
            if (c == ' ') {
                if (cur.length() > 0) { words.add(cur.toString()); cur.setLength(0); }
            } else {
                cur.append(c);
            }
        }
        if (cur.length() > 0) words.add(cur.toString());
        return words;
    }

    // -------------------------------------------------------------------------
    // Main REPL
    // -------------------------------------------------------------------------
    public static void main(String[] args) throws Exception {
        setRawMode(true);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> setRawMode(false)));

        InputStream stdin = System.in;
        StringBuilder buffer = new StringBuilder();

        System.out.print("$ ");
        System.out.flush();

        while (true) {
            int b = stdin.read();
            if (b < 0) { System.out.print("\r\n"); System.out.flush(); break; } // EOF

            if (b == 3) {
                // Ctrl+C
                buffer.setLength(0);
                System.out.print("\r\n$ ");
                System.out.flush();
                lastWasBell = false;
            } else if (b == 9) {
                // TAB
                handleTab(buffer);
            } else if (b == 127 || b == 8) {
                // Backspace
                if (buffer.length() > 0) {
                    buffer.deleteCharAt(buffer.length() - 1);
                    System.out.print("\b \b");
                    System.out.flush();
                }
                lastWasBell = false;
            } else if (b == 13 || b == 10) {
                // Enter
                setRawMode(false);
                System.out.println();
                System.out.flush();
                String input = buffer.toString().trim();
                buffer.setLength(0);
                lastWasBell = false;

                if (!input.isEmpty()) {
                    history.add(input);
                    try {
                        execute(input);
                        notifyAndReapBackgroundJobs();
                    } catch (Exception e) {
                        // ignore
                    }
                }

                setRawMode(true);
                System.out.print("$ ");
                System.out.flush();
            } else if (b >= 32 && b < 127) {
                // Printable character
                buffer.append((char) b);
                System.out.print((char) b);
                System.out.flush();
                lastWasBell = false;
            }
            // Ignore escape sequences, arrow keys, etc.
        }
    }

    // -------------------------------------------------------------------------
    // Command Structures
    // -------------------------------------------------------------------------
    public static class CommandInfo {
        public List<String> args = new ArrayList<>();
        public File redirectOutFile = null;
        public boolean appendOut = false;
        public File redirectErrFile = null;
        public boolean appendErr = false;
        public boolean isBackground = false;
    }

    private static File resolveFile(String path) {
        File file = new File(path);
        return file.isAbsolute() ? file : new File(currentDirectory, path);
    }

    // -------------------------------------------------------------------------
    // Execute
    // -------------------------------------------------------------------------
    public static void execute(String input) {
        if (input == null || input.isEmpty()) return;
        List<String> tokens = tokenize(input);
        if (tokens.contains("|")) { executePipeline(tokens); return; }
        CommandInfo info = parseInput(input);
        if (info.args.isEmpty()) return;

        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        java.io.FileOutputStream fosOut = null;
        java.io.FileOutputStream fosErr = null;
        try {
            if (info.redirectOutFile != null) {
                File p = info.redirectOutFile.getParentFile();
                if (p != null && !p.exists()) p.mkdirs();
                fosOut = new java.io.FileOutputStream(info.redirectOutFile, info.appendOut);
                System.setOut(new PrintStream(fosOut));
            }
            if (info.redirectErrFile != null) {
                File p = info.redirectErrFile.getParentFile();
                if (p != null && !p.exists()) p.mkdirs();
                fosErr = new java.io.FileOutputStream(info.redirectErrFile, info.appendErr);
                System.setErr(new PrintStream(fosErr));
            }
            executeCommand(info);
        } catch (IOException e) {
            System.err.println(e.getMessage());
        } finally {
            if (fosOut != null) { try { fosOut.close(); } catch (IOException e) {} }
            if (fosErr != null) { try { fosErr.close(); } catch (IOException e) {} }
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
    }

    // -------------------------------------------------------------------------
    // Pipeline
    // -------------------------------------------------------------------------
    private static void executePipeline(List<String> tokens) {
        List<List<String>> segments = new ArrayList<>();
        List<String> cur = new ArrayList<>();
        for (String token : tokens) {
            if (token.equals("|")) { if (!cur.isEmpty()) { segments.add(cur); cur = new ArrayList<>(); } }
            else cur.add(token);
        }
        if (!cur.isEmpty()) segments.add(cur);

        if (segments.size() < 2) {
            if (!segments.isEmpty()) { CommandInfo i = parseTokens(segments.get(0)); if (!i.args.isEmpty()) executeCommand(i); }
            return;
        }

        int n = segments.size();
        List<CommandInfo> cmds = new ArrayList<>();
        for (List<String> seg : segments) cmds.add(parseTokens(seg));

        // Check if any segment is a builtin — handle mixed pipeline
        boolean anyBuiltin = cmds.stream().anyMatch(c -> !c.args.isEmpty() && BUILTINS.contains(c.args.get(0)));
        if (anyBuiltin) {
            executeMixedPipeline(cmds);
            return;
        }

        // All external: use ProcessBuilder.startPipeline
        List<ProcessBuilder> builders = new ArrayList<>();
        for (CommandInfo cmd : cmds) {
            if (cmd.args.isEmpty()) { System.err.println("bash: syntax error near unexpected token `|'"); return; }
            ProcessBuilder pb = new ProcessBuilder(cmd.args);
            pb.directory(currentDirectory);
            builders.add(pb);
        }
        try {
            builders.get(0).redirectInput(ProcessBuilder.Redirect.INHERIT);
            CommandInfo lastCmd = cmds.get(n - 1);
            if (lastCmd.redirectOutFile != null) {
                File p = lastCmd.redirectOutFile.getParentFile();
                if (p != null && !p.exists()) p.mkdirs();
                builders.get(n - 1).redirectOutput(lastCmd.appendOut
                        ? ProcessBuilder.Redirect.appendTo(lastCmd.redirectOutFile)
                        : ProcessBuilder.Redirect.to(lastCmd.redirectOutFile));
            } else {
                builders.get(n - 1).redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }
            for (int i = 0; i < n; i++) builders.get(i).redirectError(ProcessBuilder.Redirect.INHERIT);
            List<Process> processes = ProcessBuilder.startPipeline(builders);
            for (Process p : processes) p.waitFor();
        } catch (IOException | InterruptedException e) {
            System.err.println(e.getMessage());
        }
    }

    /** Handle pipeline where some stages are builtins */
    private static void executeMixedPipeline(List<CommandInfo> cmds) {
        int n = cmds.size();
        try {
            java.io.PipedOutputStream[] pipes = new java.io.PipedOutputStream[n - 1];
            java.io.PipedInputStream[] ins = new java.io.PipedInputStream[n - 1];
            for (int i = 0; i < n - 1; i++) {
                pipes[i] = new java.io.PipedOutputStream();
                ins[i] = new java.io.PipedInputStream(pipes[i]);
            }

            List<Thread> threads = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                final int idx = i;
                final CommandInfo cmd = cmds.get(i);
                final InputStream stdinPipe = (idx == 0) ? null : ins[idx - 1];
                final java.io.OutputStream stdoutPipe = (idx == n - 1) ? null : pipes[idx];

                Thread t = new Thread(() -> {
                    try {
                        executeCommand(cmd, stdinPipe, stdoutPipe);
                        if (stdoutPipe != null) {
                            stdoutPipe.close();
                        }
                        if (stdinPipe != null) {
                            stdinPipe.close();
                        }
                    } catch (Exception e) {
                        // ignore
                    }
                });
                threads.add(t);
            }

            for (Thread t : threads) t.start();
            for (Thread t : threads) t.join();
        } catch (Exception e) {
            System.err.println(e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // Builtin + External Execution
    // -------------------------------------------------------------------------
    private static void executeCommand(CommandInfo info) {
        executeCommand(info, null, null);
    }

    private static void executeCommand(CommandInfo info, InputStream in, java.io.OutputStream out) {
        if (info.args.isEmpty()) return;
        String command = info.args.get(0);
        PrintStream ps = (out != null) ? new PrintStream(out, true) : System.out;

        if (command.equals("exit")) {
            int status = 0;
            if (info.args.size() > 1) { try { status = Integer.parseInt(info.args.get(1)); } catch (NumberFormatException e) {} }
            setRawMode(false);
            System.exit(status);
        }

        if (command.equals("jobs")) {
            int n = jobsList.size();
            for (int i = 0; i < n; i++) {
                Job job = jobsList.get(i);
                char marker = (i == n - 1) ? '+' : (i == n - 2) ? '-' : ' ';
                if (job.process.isAlive()) {
                    ps.println("[" + job.id + "]" + marker + "  Running                 " + job.command + " &");
                } else {
                    int exitCode = job.process.exitValue();
                    String statusStr = (exitCode == 0) ? "Done" : "Exit " + exitCode;
                    String spaces = " ".repeat(Math.max(1, 24 - statusStr.length()));
                    ps.println("[" + job.id + "]" + marker + "  " + statusStr + spaces + job.command);
                }
            }
            jobsList.removeIf(j -> !j.process.isAlive());
            return;
        }

        if (command.equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < info.args.size(); i++) {
                if (i > 1) sb.append(' ');
                sb.append(info.args.get(i));
            }
            ps.println(sb);
            return;
        }

        if (command.equals("pwd")) {
            ps.println(currentDirectory.getAbsolutePath());
            return;
        }

        if (command.equals("cd")) {
            if (info.args.size() < 2) return;
            String path = info.args.get(1);
            if (path.equals("~")) path = System.getenv("HOME");
            File dir = new File(path).isAbsolute() ? new File(path) : new File(currentDirectory, path);
            dir = dir.getAbsoluteFile().toPath().normalize().toFile();
            if (dir.exists() && dir.isDirectory()) currentDirectory = dir;
            else ps.println("cd: " + path + ": No such file or directory");
            return;
        }

        if (command.equals("type")) {
            if (info.args.size() < 2) return;
            String target = info.args.get(1);
            if (BUILTINS.contains(target)) { ps.println(target + " is a shell builtin"); return; }
            if (target.contains("/") || target.contains(File.separator)) {
                File f = new File(target);
                if (!f.isAbsolute()) f = new File(currentDirectory, target);
                if (f.exists() && f.canExecute()) { ps.println(target + " is " + target); return; }
            } else {
                for (String p : System.getenv("PATH").split(File.pathSeparator)) {
                    File f = new File(p, target);
                    if (f.exists() && f.canExecute()) { ps.println(target + " is " + f.getAbsolutePath()); return; }
                }
            }
            ps.println(target + ": not found");
            return;
        }

        if (command.equals("history")) {
            int limit = history.size();
            if (info.args.size() > 1) {
                try { limit = Integer.parseInt(info.args.get(1)); } catch (NumberFormatException e) {}
            }
            int start = Math.max(0, history.size() - limit);
            for (int i = start; i < history.size(); i++) {
                ps.printf("  %4d  %s%n", i + 1, history.get(i));
            }
            return;
        }

        if (command.equals("complete")) {
            List<String> a = info.args;
            if (a.size() >= 4 && a.get(1).equals("-W")) {
                String wordlist = a.get(2);
                String cmd = a.get(3);
                List<String> words = new ArrayList<>(Arrays.asList(wordlist.split("\\s+")));
                completionRegistry.put(cmd, words);
            } else if (a.size() == 1) {
                for (Map.Entry<String, List<String>> e : completionRegistry.entrySet()) {
                    ps.println("complete -W \"" + String.join(" ", e.getValue()) + "\" " + e.getKey());
                }
            } else if (a.size() >= 2 && a.get(1).equals("-r")) {
                if (a.size() >= 3) {
                    completionRegistry.remove(a.get(2));
                } else {
                    completionRegistry.clear();
                }
            }
            return;
        }

        // External command
        boolean isDirectPath = command.contains("/") || command.contains(File.separator);
        if (isDirectPath) {
            File exe = new File(command).isAbsolute() ? new File(command) : new File(currentDirectory, command);
            if (exe.exists() && exe.canExecute()) runExternalProcess(info, in, out);
            else ps.println(command + ": No such file or directory");
            return;
        }

        for (String p : System.getenv("PATH").split(File.pathSeparator)) {
            File exe = new File(p, command);
            if (exe.exists() && exe.canExecute()) { runExternalProcess(info, in, out); return; }
        }

        ps.println(command + ": command not found");
    }

    private static void runExternalProcess(CommandInfo info, InputStream customIn, java.io.OutputStream customOut) {
        try {
            ProcessBuilder pb = new ProcessBuilder(info.args);
            pb.directory(currentDirectory);
            if (info.redirectOutFile != null) {
                File p = info.redirectOutFile.getParentFile();
                if (p != null && !p.exists()) p.mkdirs();
                pb.redirectOutput(info.appendOut ? ProcessBuilder.Redirect.appendTo(info.redirectOutFile) : ProcessBuilder.Redirect.to(info.redirectOutFile));
            } else if (customOut != null) {
                pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
            } else { pb.redirectOutput(ProcessBuilder.Redirect.INHERIT); }
            
            if (info.redirectErrFile != null) {
                File p = info.redirectErrFile.getParentFile();
                if (p != null && !p.exists()) p.mkdirs();
                pb.redirectError(info.appendErr ? ProcessBuilder.Redirect.appendTo(info.redirectErrFile) : ProcessBuilder.Redirect.to(info.redirectErrFile));
            } else { pb.redirectError(ProcessBuilder.Redirect.INHERIT); }
            
            if (customIn != null) {
                pb.redirectInput(ProcessBuilder.Redirect.PIPE);
            } else { pb.redirectInput(ProcessBuilder.Redirect.INHERIT); }
            
            Process process = pb.start();
            if (customIn != null) {
                copyStreamAsync(customIn, process.getOutputStream());
            }
            if (customOut != null) {
                copyStreamAsync(process.getInputStream(), customOut);
            }
            
            if (info.isBackground) {
                long pid = process.pid();
                int jobId = getSmallestAvailableJobId();
                Job job = new Job();
                job.id = jobId; job.pid = pid;
                job.command = String.join(" ", info.args);
                job.process = process;
                jobsList.add(job);
                System.out.println("[" + jobId + "] " + pid);
            } else {
                process.waitFor();
            }
        } catch (IOException | InterruptedException e) {
            System.err.println(e.getMessage());
        }
    }

    private static void copyStreamAsync(InputStream in, java.io.OutputStream out) {
        new Thread(() -> {
            try {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    out.flush();
                }
            } catch (IOException e) {
                // ignore
            } finally {
                try { out.close(); } catch (IOException e) {}
                try { in.close(); } catch (IOException e) {}
            }
        }).start();
    }

    // -------------------------------------------------------------------------
    // Tokenizer
    // -------------------------------------------------------------------------
    public static List<String> tokenize(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingle = false, inDouble = false, inToken = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false;
                else current.append(c);
            } else if (inDouble) {
                if (c == '\\' && i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '"' || next == '\\' || next == '$') { current.append(next); i++; }
                    else current.append(c);
                } else if (c == '"') inDouble = false;
                else current.append(c);
            } else {
                switch (c) {
                    case '\\' -> {
                        if (i + 1 < input.length()) { current.append(input.charAt(++i)); inToken = true; }
                    }
                    case '\'' -> { inSingle = true; inToken = true; }
                    case '"' -> { inDouble = true; inToken = true; }
                    case ' ' -> {
                        if (inToken) { tokens.add(current.toString()); current.setLength(0); inToken = false; }
                    }
                    case '|' -> {
                        if (inToken) { tokens.add(current.toString()); current.setLength(0); inToken = false; }
                        tokens.add("|");
                    }
                    case '>' -> {
                        if (inToken) {
                            String s = current.toString();
                            if (s.equals("1") || s.equals("2")) current.append(c);
                            else { tokens.add(s); current.setLength(0); current.append(c); }
                        } else current.append(c);
                        inToken = true;
                        if (i + 1 < input.length() && input.charAt(i + 1) == '>') { current.append('>'); i++; }
                        tokens.add(current.toString()); current.setLength(0); inToken = false;
                    }
                    case '&' -> {
                        if (inToken) { tokens.add(current.toString()); current.setLength(0); }
                        current.append(c); inToken = true;
                        if (i + 1 < input.length() && input.charAt(i + 1) == '&') { current.append('&'); i++; }
                        tokens.add(current.toString()); current.setLength(0); inToken = false;
                    }
                    default -> { current.append(c); inToken = true; }
                }
            }
        }
        if (inToken) tokens.add(current.toString());
        return tokens;
    }

    // -------------------------------------------------------------------------
    // Parser
    // -------------------------------------------------------------------------
    public static CommandInfo parseTokens(List<String> tokens) {
        CommandInfo info = new CommandInfo();
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if ((token.equals(">") || token.equals("1>")) && i + 1 < tokens.size()) {
                info.redirectOutFile = resolveFile(tokens.get(++i)); info.appendOut = false;
            } else if ((token.equals(">>") || token.equals("1>>")) && i + 1 < tokens.size()) {
                info.redirectOutFile = resolveFile(tokens.get(++i)); info.appendOut = true;
            } else if (token.equals("2>") && i + 1 < tokens.size()) {
                info.redirectErrFile = resolveFile(tokens.get(++i)); info.appendErr = false;
            } else if (token.equals("2>>") && i + 1 < tokens.size()) {
                info.redirectErrFile = resolveFile(tokens.get(++i)); info.appendErr = true;
            } else if (token.equals("&")) {
                info.isBackground = true;
            } else {
                info.args.add(token);
            }
        }
        return info;
    }

    public static CommandInfo parseInput(String input) { return parseTokens(tokenize(input)); }
}