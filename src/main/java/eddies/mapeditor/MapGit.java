package eddies.mapeditor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * Uploads a map's folder with the Git the map maker has installed, as TripleA's upload guide does
 * by hand: the folder becomes a repository, what changed is committed and pushed. Logging in is
 * Git's own (its credential manager opens the browser); the editor sees no password.
 */
@UtilityClass
class MapGit {
  // as MapFolder.zip: backups, what a failed save left and Draw's layers, at the top or beside
  // the map's files, are no part of the map
  private static final List<String> LEFT_OUT =
      List.of("*.bak", "*.saving", "/draw/", "/map/draw/");
  // a folder that came with a .git, eg a clone or someone's zip, runs none of its programs here
  private static final List<String> NO_PROGRAMS =
      List.of("git", "-c", "core.hooksPath=/dev/null", "-c", "core.fsmonitor=false");

  record Result(int code, String output) {}

  /** Whether the program git answers on this computer. */
  static boolean installed() {
    try {
      // a Mac without the developer tools has a git that only opens the system's offer to
      // install them: asked first, so opening Publish never does
      return (!System.getProperty("os.name", "").startsWith("Mac")
              || run(Path.of("."), List.of("xcode-select", "-p")).code() == 0)
          && run(Path.of("."), "--version").code() == 0;
    } catch (final IOException e) {
      return false;
    }
  }

  /** Where the map's folder uploads to, if it is a repository of its own with an origin. */
  static Optional<String> remote(final Path root) {
    // only its own: a folder inside another repository would answer with that one's
    if (!Files.exists(root.resolve(".git"))) {
      return Optional.empty();
    }
    try {
      final Result origin = run(root, "remote", "get-url", "origin");
      return origin.code() == 0 ? Optional.of(origin.output().strip()) : Optional.empty();
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  /**
   * Commits what changed in the map's folder and pushes it to the address, making the folder a
   * repository first. Changes no file of the map.
   *
   * @throws IOException with what Git said, eg a login refused or an address that is none
   */
  static void upload(final Path root, final String address, final String message)
      throws IOException {
    // an address is never an option of git
    if (address.isBlank() || address.startsWith("-")) {
      throw new IOException("\"" + address + "\" is no repository's address");
    }
    if (Files.isRegularFile(root.resolve(".git"))) {
      // its exclude file is elsewhere: nothing uploaded with the backups in it
      throw new IOException(
          "The map's folder is a Git worktree or submodule: upload it with Git itself.");
    }
    if (!Files.exists(root.resolve(".git"))) {
      git(root, "init");
    }
    leaveOut(root);
    git(root, "remote", remote(root).isPresent() ? "set-url" : "add", "origin", address);
    git(root, "add", "-A");
    if (run(root, "diff", "--cached", "--quiet").code() != 0) {
      // git commits for nobody: a map maker who never told Git a name or an email still uploads
      final List<String> commit = new ArrayList<>();
      if (run(root, "config", "user.name").output().isBlank()) {
        commit.addAll(List.of("-c", "user.name=Map maker"));
      }
      if (run(root, "config", "user.email").output().isBlank()) {
        commit.addAll(List.of("-c", "user.email=mapmaker@localhost"));
      }
      commit.addAll(List.of("commit", "-m", message));
      git(root, commit.toArray(String[]::new));
    }
    git(root, "push", "-u", "origin", "HEAD");
  }

  // in the repository's own exclude file, so the map gets no .gitignore it did not have
  private static void leaveOut(final Path root) throws IOException {
    final Path exclude = root.resolve(".git").resolve("info").resolve("exclude");
    Files.createDirectories(exclude.getParent());
    // read byte for char: whatever the file's encoding, its lines are found and kept
    final String has =
        Files.exists(exclude) ? Files.readString(exclude, StandardCharsets.ISO_8859_1) : "";
    final List<String> lines = has.lines().toList();
    final List<String> missing = LEFT_OUT.stream().filter(line -> !lines.contains(line)).toList();
    if (!missing.isEmpty()) {
      Files.writeString(
          exclude,
          (has.isEmpty() || has.endsWith("\n") ? "" : "\n") + String.join("\n", missing) + "\n",
          StandardCharsets.ISO_8859_1,
          StandardOpenOption.CREATE,
          StandardOpenOption.APPEND);
    }
  }

  /** Runs git in the folder and returns what it wrote. */
  static String git(final Path folder, final String... arguments) throws IOException {
    final Result result = run(folder, arguments);
    if (result.code() != 0) {
      throw new IOException(result.output().strip());
    }
    return result.output();
  }

  private static Result run(final Path folder, final String... arguments) throws IOException {
    final List<String> command = new ArrayList<>(NO_PROGRAMS);
    command.addAll(List.of(arguments));
    return run(folder, command);
  }

  // without a time limit: a login in the browser and a big map's upload take as long as they take
  private static Result run(final Path folder, final List<String> command) throws IOException {
    final ProcessBuilder builder =
        new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true);
    // no console to ask on: git and ssh fail and say so instead of waiting for an answer for ever
    builder.environment().put("GIT_TERMINAL_PROMPT", "0");
    builder.environment().putIfAbsent("GIT_SSH_COMMAND", "ssh -oBatchMode=yes");
    // an address is a place, never a program to run (git's ext:: transport)
    builder.environment().put("GIT_ALLOW_PROTOCOL", "https:http:ssh:git:file");
    final Process process = builder.start();
    process.getOutputStream().close();
    final String output =
        new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    try {
      return new Result(process.waitFor(), output);
    } catch (final InterruptedException e) {
      process.destroy();
      Thread.currentThread().interrupt();
      throw new IOException("Git was stopped", e);
    }
  }
}
