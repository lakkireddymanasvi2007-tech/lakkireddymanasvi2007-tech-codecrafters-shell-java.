import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {

    private static File currentDirectory =
            new File(System.getProperty("user.dir"));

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
            for (Job job : jobsList) {
                if (job.id == id) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return id;
            }
            id++;
        }
    }

    public static void main(String[] args) {
        try (Scanner scanner = new Scanner(System.in)) {
            while (true) {
                System.out.print("$ ");
                System.out.flush();

                if (!scanner.hasNextLine()) {
                    break;
                }

                String input = scanner.nextLine();

                execute(input);
                notifyAndReapBackgroundJobs();
            }
        }
    }

    private static void notifyAndReapBackgroundJobs() {
        int n = jobsList.size();
        List<Job> toRemove = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Job job = jobsList.get(i);
            if (!job.process.isAlive()) {
                char marker = ' ';
                if (i == n - 1) {
                    marker = '+';
                } else if (i == n - 2) {
                    marker = '-';
                }

                int exitCode = job.process.exitValue();
                String statusStr = (exitCode == 0) ? "Done" : "Exit " + exitCode;
                int spacesCount = 24 - statusStr.length();
                String spaces = " ".repeat(Math.max(1, spacesCount));
                System.out.println("[" + job.id + "]" + marker + "  " + statusStr + spaces + job.command);
                toRemove.add(job);
            }
        }
        jobsList.removeAll(toRemove);
    }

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
        if (!file.isAbsolute()) {
            file = new File(currentDirectory, path);
        }
        return file;
    }

    public static void execute(String input) {
        if (input == null || input.isEmpty()) {
            return;
        }

        CommandInfo info = parseInput(input);

        if (info.args.isEmpty()) {
            return;
        }

        java.io.PrintStream originalOut = System.out;
        java.io.PrintStream originalErr = System.err;
        java.io.FileOutputStream fosOut = null;
        java.io.FileOutputStream fosErr = null;

        try {
            if (info.redirectOutFile != null) {
                File parent = info.redirectOutFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                fosOut = new java.io.FileOutputStream(info.redirectOutFile, info.appendOut);
                System.setOut(new java.io.PrintStream(fosOut));
            }
            if (info.redirectErrFile != null) {
                File parent = info.redirectErrFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                fosErr = new java.io.FileOutputStream(info.redirectErrFile, info.appendErr);
                System.setErr(new java.io.PrintStream(fosErr));
            }

            executeCommand(info);
        } catch (IOException e) {
            System.err.println(e.getMessage());
        } finally {
            if (fosOut != null) {
                try { fosOut.close(); } catch (IOException e) {}
            }
            if (fosErr != null) {
                try { fosErr.close(); } catch (IOException e) {}
            }
            System.setOut(originalOut);
            System.setErr(originalErr);
        }
    }

    private static void executeCommand(CommandInfo info) {
        List<String> inputs = info.args;
        String command = inputs.get(0);

        // exit
        if (command.equals("exit")) {
            int status = 0;
            if (inputs.size() > 1) {
                try {
                    status = Integer.parseInt(inputs.get(1));
                } catch (NumberFormatException e) {
                }
            }
            System.exit(status);
        }

        // jobs
        if (command.equals("jobs")) {
            int n = jobsList.size();
            for (int i = 0; i < n; i++) {
                Job job = jobsList.get(i);
                char marker = ' ';
                if (i == n - 1) {
                    marker = '+';
                } else if (i == n - 2) {
                    marker = '-';
                }

                if (job.process.isAlive()) {
                    System.out.println("[" + job.id + "]" + marker + "  Running                 " + job.command + " &");
                } else {
                    int exitCode = job.process.exitValue();
                    String statusStr = (exitCode == 0) ? "Done" : "Exit " + exitCode;
                    int spacesCount = 24 - statusStr.length();
                    String spaces = " ".repeat(Math.max(1, spacesCount));
                    System.out.println("[" + job.id + "]" + marker + "  " + statusStr + spaces + job.command);
                }
            }
            jobsList.removeIf(job -> !job.process.isAlive());
            return;
        }

        // echo
        if (command.equals("echo")) {
            for (int i = 1; i < inputs.size(); i++) {
                if (i > 1) {
                    System.out.print(" ");
                }
                System.out.print(inputs.get(i));
            }
            System.out.println();
            return;
        }

        // pwd
        if (command.equals("pwd")) {
            System.out.println(currentDirectory.getAbsolutePath());
            return;
        }

        // cd
        if (command.equals("cd")) {
            if (inputs.size() < 2) {
                return;
            }

            String path = inputs.get(1);

            if (path.equals("~")) {
                path = System.getenv("HOME");
            }

            File dir;

            if (new File(path).isAbsolute()) {
                dir = new File(path);
            } else {
                dir = new File(currentDirectory, path);
            }

            dir = dir.getAbsoluteFile().toPath().normalize().toFile();

            if (dir.exists() && dir.isDirectory()) {
                currentDirectory = dir;
            } else {
                System.out.println(
                        "cd: " + path + ": No such file or directory");
            }

            return;
        }

        // type
        if (command.equals("type")) {
            if (inputs.size() < 2) {
                return;
            }

            String target = inputs.get(1);

            if (target.equals("echo")
                    || target.equals("exit")
                    || target.equals("type")
                    || target.equals("pwd")
                    || target.equals("cd")
                    || target.equals("jobs")) {

                System.out.println(target + " is a shell builtin");
                return;
            }

            if (target.contains("/") || target.contains(File.separator)) {
                File file = new File(target);
                if (!file.isAbsolute()) {
                    file = new File(currentDirectory, target);
                }
                if (file.exists() && file.canExecute()) {
                    System.out.println(target + " is " + target);
                    return;
                }
            } else {
                String[] paths = System.getenv("PATH").split(java.io.File.pathSeparator);
                for (String p : paths) {
                    File file = new File(p, target);
                    if (file.exists() && file.canExecute()) {
                        System.out.println(
                                target + " is " + file.getAbsolutePath());
                        return;
                    }
                }
            }

            System.out.println(target + ": not found");
            return;
        }

        // external commands - check direct path first
        boolean isDirectPath = command.contains("/") || command.contains(File.separator);
        if (isDirectPath) {
            File executableFile = new File(command);
            if (!executableFile.isAbsolute()) {
                executableFile = new File(currentDirectory, command);
            }
            if (executableFile.exists() && executableFile.canExecute()) {
                runExternalProcess(info);
            } else {
                System.out.println(command + ": No such file or directory");
            }
            return;
        }

        // external commands - search PATH
        String[] paths = System.getenv("PATH").split(java.io.File.pathSeparator);

        for (String p : paths) {
            File executable = new File(p, command);

            if (executable.exists() && executable.canExecute()) {
                runExternalProcess(info);
                return;
            }
        }

        System.out.println(command + ": command not found");
    }

    private static void runExternalProcess(CommandInfo info) {
        try {
            ProcessBuilder pb = new ProcessBuilder(info.args);
            pb.directory(currentDirectory);

            if (info.redirectOutFile != null) {
                File parent = info.redirectOutFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                pb.redirectOutput(info.appendOut ? ProcessBuilder.Redirect.appendTo(info.redirectOutFile) : ProcessBuilder.Redirect.to(info.redirectOutFile));
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }

            if (info.redirectErrFile != null) {
                File parent = info.redirectErrFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                pb.redirectError(info.appendErr ? ProcessBuilder.Redirect.appendTo(info.redirectErrFile) : ProcessBuilder.Redirect.to(info.redirectErrFile));
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }

            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);

            Process process = pb.start();
            if (info.isBackground) {
                long pid = process.pid();
                int jobId = getSmallestAvailableJobId();
                Job job = new Job();
                job.id = jobId;
                job.pid = pid;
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

    public static List<String> tokenize(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean insideSingleQuote = false;
        boolean insideDoubleQuote = false;
        boolean inToken = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (insideSingleQuote) {
                if (c == '\'') {
                    insideSingleQuote = false;
                } else {
                    current.append(c);
                }
            } else if (insideDoubleQuote) {
                if (c == '\\') {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);
                        if (next == '"' || next == '\\' || next == '$') {
                            current.append(next);
                            i++;
                        } else {
                            current.append(c);
                        }
                    } else {
                        current.append(c);
                    }
                } else if (c == '"') {
                    insideDoubleQuote = false;
                } else {
                    current.append(c);
                }
            } else {
                if (c == '\\') {
                    if (i + 1 < input.length()) {
                        current.append(input.charAt(i + 1));
                        i++;
                        inToken = true;
                    }
                } else if (c == '\'') {
                    insideSingleQuote = true;
                    inToken = true;
                } else if (c == '"') {
                    insideDoubleQuote = true;
                    inToken = true;
                } else if (c == ' ') {
                    if (inToken) {
                        tokens.add(current.toString());
                        current.setLength(0);
                        inToken = false;
                    }
                } else if (c == '>') {
                    if (inToken) {
                        String currStr = current.toString();
                        if (currStr.equals("1") || currStr.equals("2")) {
                            // append > to make "1>" or "2>"
                            current.append(c);
                        } else {
                            tokens.add(currStr);
                            current.setLength(0);
                            current.append(c);
                        }
                    } else {
                        current.append(c);
                    }
                    inToken = true;
                    if (i + 1 < input.length() && input.charAt(i + 1) == '>') {
                        current.append('>');
                        i++;
                    }
                    tokens.add(current.toString());
                    current.setLength(0);
                    inToken = false;
                } else if (c == '&') {
                    if (inToken) {
                        tokens.add(current.toString());
                        current.setLength(0);
                    }
                    current.append(c);
                    inToken = true;
                    if (i + 1 < input.length() && input.charAt(i + 1) == '&') {
                        current.append('&');
                        i++;
                    }
                    tokens.add(current.toString());
                    current.setLength(0);
                    inToken = false;
                } else {
                    current.append(c);
                    inToken = true;
                }
            }
        }

        if (inToken) {
            tokens.add(current.toString());
        }

        return tokens;
    }

    public static CommandInfo parseInput(String input) {
        List<String> tokens = tokenize(input);
        CommandInfo info = new CommandInfo();

        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if (token.equals(">") || token.equals("1>")) {
                if (i + 1 < tokens.size()) {
                    info.redirectOutFile = resolveFile(tokens.get(i + 1));
                    info.appendOut = false;
                    i++;
                }
            } else if (token.equals(">>") || token.equals("1>>")) {
                if (i + 1 < tokens.size()) {
                    info.redirectOutFile = resolveFile(tokens.get(i + 1));
                    info.appendOut = true;
                    i++;
                }
            } else if (token.equals("2>")) {
                if (i + 1 < tokens.size()) {
                    info.redirectErrFile = resolveFile(tokens.get(i + 1));
                    info.appendErr = false;
                    i++;
                }
            } else if (token.equals("2>>")) {
                if (i + 1 < tokens.size()) {
                    info.redirectErrFile = resolveFile(tokens.get(i + 1));
                    info.appendErr = true;
                    i++;
                }
            } else if (token.equals("&")) {
                info.isBackground = true;
            } else {
                info.args.add(token);
            }
        }
        return info;
    }
}