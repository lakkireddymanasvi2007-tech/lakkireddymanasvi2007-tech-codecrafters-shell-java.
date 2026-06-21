import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.Set;

public class Main {

    private static final Set<String> BUILTINS = Set.of("echo", "exit", "type", "pwd", "cd");
    private static File currentDirectory = new File(System.getProperty("user.dir"));

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            System.out.flush();

            if (!scanner.hasNextLine()) {
                break;
            }

            String input = scanner.nextLine().trim();
            if (input.isEmpty()) {
                continue;
            }

            List<String> tokens = tokenize(input);
            String command = tokens.get(0);
            List<String> cmdArgs = tokens.subList(1, tokens.size());

            switch (command) {
                case "exit" -> {
                    int code = cmdArgs.isEmpty() ? 0 : Integer.parseInt(cmdArgs.get(0));
                    System.exit(code);
                }
                case "echo" -> System.out.println(String.join(" ", cmdArgs));
                case "type" -> handleType(cmdArgs);
                case "pwd" -> System.out.println(currentDirectory.getAbsolutePath());
                case "cd" -> handleCd(cmdArgs);
                default -> runExternal(command, cmdArgs);
            }
        }
    }

    private static void handleType(List<String> args) {
        if (args.isEmpty()) return;
        String cmd = args.get(0);
        if (BUILTINS.contains(cmd)) {
            System.out.println(cmd + " is a shell builtin");
            return;
        }
        String path = findOnPath(cmd);
        if (path != null) {
            System.out.println(cmd + " is " + path);
        } else {
            System.out.println(cmd + ": not found");
        }
    }

    private static void handleCd(List<String> args) {
        if (args.isEmpty()) return;
        String path = args.get(0);

        File target;
        if (path.equals("~")) {
            String home = System.getenv("HOME");
            if (home == null) return;
            target = new File(home);
        } else if (path.startsWith("/")) {
            target = new File(path);
        } else {
            target = new File(currentDirectory, path);
        }

        // Normalize away any .. or . segments
        target = target.getAbsoluteFile();

        if (!target.exists() || !target.isDirectory()) {
            System.out.println("cd: " + path + ": No such file or directory");
        } else {
            currentDirectory = target;
        }
    }

    private static void runExternal(String command, List<String> args) throws Exception {
        String execPath = findOnPath(command);
        if (execPath == null) {
            System.out.println(command + ": command not found");
            return;
        }
        List<String> cmd = new ArrayList<>();
        cmd.add(execPath);
        cmd.addAll(args);
        Process process = new ProcessBuilder(cmd).directory(currentDirectory).inheritIO().start();
        process.waitFor();
    }

    private static String findOnPath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;
        for (String dir : pathEnv.split(File.pathSeparator)) {
            File candidate = new File(dir, command);
            if (candidate.isFile() && candidate.canExecute()) {
                return candidate.getAbsolutePath();
            }
        }
        return null;
    }

    // Minimal tokenizer that splits on whitespace (handles quoted strings).
    private static List<String> tokenize(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (inSingle) {
                if (c == '\'') inSingle = false;
                else current.append(c);
            } else if (inDouble) {
                if (c == '"') inDouble = false;
                else if (c == '\\' && i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                    } else current.append(c);
                } else {
                    current.append(c);
                }
            } else {
                if (c == '\'') {
                    inSingle = true;
                } else if (c == '"') {
                    inDouble = true;
                } else if (Character.isWhitespace(c)) {
                    if (current.length() > 0) {
                        tokens.add(current.toString());
                        current.setLength(0);
                    }
                } else {
                    current.append(c);
                }
            }
        }
        if (current.length() > 0) tokens.add(current.toString());
        return tokens;
    }
}
