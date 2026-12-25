(ns csv-cleaver.package-task-test
  "`bb package`: the task's wiring (dev/package_task.clj and its task in
   bb.edn), and the one thing a build script must never do to the folder
   finished installers are kept in.

   Two rules are held here, both stated before the code was written.

   The task takes its root as a full path and names the script under it, so it
   builds the copy of the repository it belongs to from whatever folder it is
   started in. Before, it ran `./package/build-mac.sh`: a path read against
   the working directory, which a second copy of the repository could only
   reach by changing folder first.

   And no build script empties `dist`. Installers of earlier versions are kept
   there, and they are not the build's to delete: a build removes at most the
   file it is about to write. Before, every script began by deleting the
   folder.

   The scripts are checked as source, as csv-cleaver.packaging-test checks
   them and for the same reason: running one takes minutes and needs jpackage.
   What a real build leaves in `dist` is seen by building, and the ledger
   records that run. Apart from one harmless shell on Unix, nothing here
   starts a process: the build is a stand-in."
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [csv-cleaver.test-util :as tu]
   [package-task])
  (:import
   (java.io File StringWriter)))

(def ^:private ^File root
  "This checkout, found from this file's own place on the classpath, not from
   wherever the JVM happened to be started."
  (let [^File here (io/file (io/resource "csv_cleaver/package_task_test.clj"))]
    (-> here .getParentFile .getParentFile .getParentFile)))

(defn- project-file [& parts]
  (slurp (apply io/file root parts)))

(defn- run-with
  "Runs the task over `project` for the platform `os-name`, with a stand-in
   build that answers `code`. Returns [result calls output], where calls are
   the [folder command] pairs the stand-in was started with."
  [project os-name code]
  (let [calls  (atom [])
        out    (StringWriter.)
        result (binding [*out* out]
                 (package-task/run (str project) os-name
                                   (fn [dir command]
                                     (swap! calls conj [dir command])
                                     code)))]
    [result @calls (str out)]))

;; ── The task ────────────────────────────────────────────────────────────────

(deftest the-script-is-named-by-its-full-path-under-the-root
  (testing "the root it is given, and the script inside that root: nothing
            about the folder the process was started in"
    (tu/with-temp-dir [project]
      (tu/write-file project "package/build-mac.sh" "")
      (let [[code calls]    (run-with project "Mac OS X" 0)
            [[dir command]] calls
            expected        (str (io/file (str project) "package" "build-mac.sh"))]
        (is (= 0 code))
        (is (= 1 (count calls)) "the build is started once")
        (is (= (str project) dir) "in the root it was given")
        (is (= [expected] command) "the script by its full path, and nothing else")
        (is (.isAbsolute (io/file (str (first command)))))))))

(deftest the-platform-picks-the-script
  (testing "as the task always chose: the macOS script on a Mac (the JVM has
            reported it under both names), the Linux script everywhere else"
    (tu/with-temp-dir [project]
      (tu/write-file project "package/build-mac.sh" "")
      (tu/write-file project "package/build-linux.sh" "")
      (doseq [[os-name script] [["Mac OS X" "build-mac.sh"]
                                ["macOS" "build-mac.sh"]
                                ["Linux" "build-linux.sh"]]]
        (let [[_ [[_ command]]] (run-with project os-name 0)]
          (is (= [(str (io/file (str project) "package" script))] command)
              os-name))))))

(deftest the-builds-own-status-is-the-tasks
  (testing "a build that failed must not come back as a build that passed"
    (tu/with-temp-dir [project]
      (tu/write-file project "package/build-mac.sh" "")
      (doseq [status [0 1 7]]
        (is (= status (first (run-with project "Mac OS X" status))))))))

(deftest a-root-that-is-not-a-full-path-is-refused
  (testing "\".\" is the folder the process happens to be in: the thing the
            task must never build from. The repository's own script exists at
            that relative path whenever the suite runs from the root, so only
            the check on the root itself can refuse it"
    (doseq [relative ["." "" "package/.."]]
      (let [[code calls out] (run-with relative "Mac OS X" 0)]
        (is (not (zero? code)) (pr-str relative))
        (is (empty? calls) "nothing is started")
        (is (str/includes? out "REFUSED") (pr-str relative))))))

(deftest a-root-without-the-script-is-refused
  (testing "a folder that is not a copy of the repository: say which script
            was looked for, and start nothing"
    (tu/with-temp-dir [project]
      (let [[code calls out] (run-with project "Mac OS X" 0)]
        (is (not (zero? code)))
        (is (empty? calls) "nothing is started")
        (is (str/includes? out "REFUSED"))
        (is (str/includes? out (str (io/file (str project) "package" "build-mac.sh")))
            "the path that was looked for is named")))))

(deftest the-real-build-process-runs-in-the-folder-it-is-given
  (testing "the stand-in above is handed the folder as an argument; the real
            process has to be started in it, and its status has to come back.
            A shell that writes down where it is and leaves with a status of
            its own shows both. Unix only: there is no /bin/sh to ask on
            Windows"
    (when-not (str/starts-with? (System/getProperty "os.name") "Windows")
      (tu/with-temp-dir [dir]
        (let [^File where (io/file (str dir) "where.txt")
              code        (package-task/run-process
                           (str dir)
                           ["/bin/sh" "-c" (str "pwd -P > '" where "'; exit 7")])]
          (is (= 7 code) "the process's own status")
          (is (= (.getCanonicalPath (io/file (str dir))) (str/trim (slurp where)))
              "started in the folder it was given"))))))

(deftest the-task-takes-its-root-from-its-own-file
  (testing "bb sets babashka.config to the bb.edn it was started with, so the
            folder that file lives in is the copy to build — whatever the
            working directory is. And the task leaves with the build's status"
    (let [bb   (project-file "bb.edn")
          task (str (second (re-find #"(?s)\n  package\s*\{(.*?)\n\s*\n  [a-z]" bb)))]
      (is (not (str/blank? task)) "the package task was found")
      (is (re-find #"\[package-task\]" bb) "the tasks require the namespace")
      (is (re-find #"root\s+\(str \(fs/parent \(fs/absolutize \(System/getProperty \"babashka\.config\"\)\)\)\)" task)
          "the root is the folder bb.edn lives in")
      (is (re-find #"code\s+\(package-task/run root\)\]\s+\(when-not \(zero\? code\) \(System/exit code\)\)" task)
          "the task exits with the build's own status when it is not zero")
      (is (not (re-find #"\./package" task))
          "no path read against the working directory"))))

;; ── The scripts: `dist` is never emptied ────────────────────────────────────

(defn- build-scripts
  "Every build script in package/, read from the folder: one added later is
   held to the same rule without anybody remembering to list it."
  []
  (->> (.listFiles (io/file root "package"))
       (filter (fn [^File f]
                 (and (.isFile f) (re-matches #"build-.*\.(sh|bat)" (.getName f)))))
       (sort-by (fn [^File f] (.getName f)))))

(defn- code-lines
  "A script's lines with its prose removed, trimmed. Prose has to go: the
   scripts explain at length what they must not do, in the very words a check
   like this looks for."
  [text]
  (->> (str/split-lines text)
       (map str/trim)
       (remove str/blank?)
       (remove #(re-matches #"(#|REM\b|rem\b).*" %))))

(def ^:private deleting
  "A line that deletes something: rm in the shell scripts; rmdir, rd, del and
   erase in the batch file."
  #"(^|[\s(&|;])(rm|rmdir|rd|del|erase)\s")

(def ^:private recursive
  "The options that make a delete take a whole folder: -r in any spelling for
   rm, /s for rmdir and del."
  #"\s(-[A-Za-z]*[rR][A-Za-z]*|/[sS])(\s|$)")

(def ^:private names-dist
  "The folder itself, by its variable or by its name."
  #"DIST_DIR|(^|[\s\"'/\\])dist([\s\"'/\\]|$)")

(defn- dist-derived
  "Variables whose value is built from the dist folder, name → value: a file
   inside it that a script goes on to name."
  [lines]
  (into {}
        (keep (fn [line]
                (when-let [[_ k v] (or (re-matches #"([A-Za-z_][A-Za-z0-9_]*)=(.*DIST_DIR.*)" line)
                                       (re-matches #"(?i)set\s+([A-Za-z_][A-Za-z0-9_]*)=(.*DIST_DIR.*)" line))]
                  (when-not (= "DIST_DIR" k) [k v])))
              lines)))

(defn- names-variable? [line k]
  (boolean (re-find (re-pattern (str "\\$\\{?" k "\\b|%" k "%")) line)))

(deftest the-scripts-are-found-and-read-as-code
  (testing "a check that reads the wrong thing passes everything below. Each
            script must be seen to name its dist folder and to delete
            something (its staging folder), or the sweep is reading prose"
    (let [scripts (build-scripts)]
      (is (= ["build-linux.sh" "build-mac.sh" "build-windows.bat"]
             (mapv (fn [^File f] (.getName f)) scripts))
          "the three platforms' scripts, read from the folder")
      (doseq [^File script scripts
              :let [lines (code-lines (slurp script))]]
        (is (some #(re-matches #"(?i)(set\s+)?DIST_DIR=\"?dist\"?" %) lines)
            (str (.getName script) " — the folder installers go to is dist"))
        (is (some #(re-find deleting %) lines)
            (str (.getName script) " — no deleting line was recognised"))))))

(deftest no-build-script-deletes-the-folder-installers-are-kept-in
  (testing "installers of earlier versions are kept in dist; a build that
            begins by deleting the folder takes them with it. No line that
            deletes may name the folder"
    (doseq [^File script (build-scripts)
            line (code-lines (slurp script))
            :when (re-find deleting line)]
      (is (not (re-find names-dist line))
          (str (.getName script) " deletes the dist folder: " line)))))

(deftest a-build-removes-from-dist-only-the-file-it-is-about-to-write
  (testing "a script may clear the way for its own output. What it removes
            must then be one file, never a folder's worth, and a file whose
            name carries the version being built — so it can never be an
            earlier version's installer"
    (doseq [^File script (build-scripts)
            :let [lines   (code-lines (slurp script))
                  derived (dist-derived lines)]
            line lines
            :when (re-find deleting line)
            [k v] derived
            :when (names-variable? line k)]
      (is (not (re-find recursive line))
          (str (.getName script) " removes " k " with a folder-wide delete: " line))
      (is (str/includes? v "APP_VERSION")
          (str (.getName script) " removes " k ", which is not named for this version: " v)))))

(deftest making-the-folder-does-not-fail-when-it-is-already-there
  (testing "with dist no longer deleted first, it is usually there already.
            mkdir -p accepts that; the batch file's mkdir does not, so there
            it has to be asked for only when the folder is missing"
    (doseq [^File script (build-scripts)
            line (code-lines (slurp script))
            :when (and (re-find #"(^|\s)mkdir\s" line) (re-find #"DIST_DIR" line))]
      (if (str/ends-with? (.getName script) ".bat")
        (is (re-find #"(?i)if not exist \"%DIST_DIR%\" mkdir \"%DIST_DIR%\"" line)
            (str (.getName script) ": " line))
        (is (re-find #"mkdir -p\s" line)
            (str (.getName script) ": " line))))))

(deftest the-macos-build-shows-it-wrote-the-image-it-names
  (testing "the old image of this version is removed before jpackage writes
            the new one, and the script fails if the file is not there
            afterwards. Otherwise a build that wrote nothing, or wrote under
            another name, would leave yesterday's image standing as today's"
    (let [lines   (vec (code-lines (project-file "package" "build-mac.sh")))
          at      (fn [pattern] (first (keep-indexed (fn [i l] (when (re-find pattern l) i)) lines)))
          removed (at #"^rm -f \"\$DMG\"$")
          written (at #"--type dmg")
          checked (at #"^if \[ ! -f \"\$DMG\" \]; then$")]
      (is (some? written) "the disk image step was found")
      (is (some? removed) "the image of this version is removed")
      (is (some? checked) "the image is looked for after the build")
      (when (and removed written checked)
        (is (< removed written checked)
            "removed first, then written, then looked for")
        (is (some #(= "exit 1" %) (take 4 (drop checked lines)))
            "a missing image fails the build")))))
