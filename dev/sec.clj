(ns sec
  "bb sec — every alias's dependencies against GitHub's advisory database,
   with clj-watson (the :clj-watson alias in deps.edn).

   The scan fails on any finding. A finding is answered by raising or
   pinning the dependency; where that is not possible, by a dated entry in
   an allow-list that is reviewed, never by loosening this command.

   The token is GITHUB_TOKEN from the environment (CI passes the job's own),
   else the GitHub CLI's login. clj-watson sends it to GitHub's GraphQL API
   and nowhere else (read in its source at the pinned commit, 2026-12-25).
   It is never printed here. Without a token nothing is scanned, and that is
   a failure: a scan that asked nothing must not look like a clean one.

   Ported 2026-12-25 from a sibling project's `sec` task: the same command
   line, the same order of token sources.

   The root is an argument — bb.edn passes the folder it lives in — never
   the working directory. Plain Clojure: loadable by bb (the task) and by
   the JVM (the test suite, which pins these functions)."
  (:require [clojure.java.shell :as sh]
            [clojure.string :as str]))

(defn scan-command
  "The clj-watson command line: this deps.edn, every alias (-a *), GitHub's
   advisory database, and a non-zero exit on any finding (-f)."
  [deps-path]
  ["clojure" "-M:clj-watson" "scan" "-p" deps-path "-a" "*" "-t" "github-advisory" "-f"])

(defn cli-token
  "The GitHub CLI's token, or nil when gh is absent or not signed in."
  []
  (try
    (let [{:keys [exit out]} (sh/sh "gh" "auth" "token")]
      (when (zero? exit) out))
    (catch java.io.IOException _ nil)))

(defn token
  "[token source], the environment first and then the GitHub CLI; nil when
   neither gives one. `env` is a map of the environment, `from-cli` a
   function of no arguments."
  [env from-cli]
  (let [clean (fn [s] (not-empty (str/trim (str s))))]
    (if-let [t (clean (get env "GITHUB_TOKEN"))]
      [t "GITHUB_TOKEN in the environment"]
      (when-let [t (clean (from-cli))]
        [t "the GitHub CLI's login"]))))

(defn run-process
  "Runs the command in dir with extra-env added to the environment, its
   output going straight to this process's own; returns the exit code."
  [dir extra-env command]
  (let [pb (ProcessBuilder. ^java.util.List (vec command))]
    (.directory pb (java.io.File. ^String dir))
    (.putAll (.environment pb) ^java.util.Map extra-env)
    (.inheritIO pb)
    (.waitFor (.start pb))))

(def ^:private not-run 1)

(defn run
  "The command: returns the exit code — the scan's own, or a failure when
   there is no token to scan with. `runner` is a function of
   [dir extra-env command] returning an exit code (a real process by
   default; injected by the tests)."
  ([root] (run root (System/getenv) cli-token run-process))
  ([root env from-cli runner]
   (if-let [[t source] (token env from-cli)]
     (do (println (str "sec: clj-watson, GitHub's advisory database, every alias; token from " source))
         (runner root {"GITHUB_TOKEN" t} (scan-command "deps.edn")))
     (do (println "sec: NOT RUN — no GITHUB_TOKEN in the environment and no token from the GitHub CLI (gh auth login)")
         not-run))))
