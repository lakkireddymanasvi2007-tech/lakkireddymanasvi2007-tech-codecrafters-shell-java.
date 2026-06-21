import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {

    private static File currentDirectory =
            new File(System.getProperty("user.dir"));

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
            }
        }
    }

    public static void execute(String input) {
        if (input == null || input.isEmpty()) {
            return;
        }

        List<String> inputs = parseInput(input);

        if (inputs.isEmpty()) {
            return;
        }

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
                    || target.equals("cd")) {

                System.out.println(target + " is a shell builtin");
                return;
            }

            String[] paths = System.getenv("PATH").split(java.io.File.pathSeparator);

            for (String p : paths) {
                File file = new File(p, target);

                if (file.exists() && file.canExecute()) {
                    System.out.println(
                            target + " is " + file.getAbsolutePath());
                    return;
                }
            }

            System.out.println(target + ": not found");
            return;
        }

        // external commands
        String[] paths = System.getenv("PATH").split(java.io.File.pathSeparator);

        for (String p : paths) {
            File executable = new File(p, command);

            if (executable.exists() && executable.canExecute()) {
                try {
                    ProcessBuilder pb = new ProcessBuilder(inputs);
                    pb.directory(currentDirectory);
                    pb.inheritIO();

                    Process process = pb.start();
                    process.waitFor();
                } catch (IOException | InterruptedException e) {
                }

                return;
            }
        }

        System.out.println(command + ": command not found");
    }

    public static List<String> parseInput(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean insideSingleQuote = false;
        boolean inToken = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (insideSingleQuote) {
                if (c == '\'') {
                    insideSingleQuote = false;
                } else {
                    current.append(c);
                }
            } else {
                if (c == '\'') {
                    insideSingleQuote = true;
                    inToken = true;
                } else if (c == ' ') {
                    if (inToken) {
                        args.add(current.toString());
                        current.setLength(0);
                        inToken = false;
                    }
                } else {
                    current.append(c);
                    inToken = true;
                }
            }
        }

        if (inToken) {
            args.add(current.toString());
        }

        return args;
    }
}