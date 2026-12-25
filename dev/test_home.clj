(ns test-home
  "bb test-home — the whole test suite once more, in a Java process whose home
   is a scratch folder inside target, where a seeded settings file waits in
   each of the places R54 names. The task fails when a seeded file has been
   rewritten, or is gone, once the run has ended.

   Why it exists: a test that saves settings for real, or registers the
   application's real shutdown hook, writes the settings file of whoever runs
   the tests — as the test process ends, after the last assertion has passed.
   Found on 2026-12-25: every local test run since August had put the
   developer's own settings back to the starting values. No test inside the
   suite can see that. A run in a home of its own can.

   It reads the repository, writes only under <root>/target/test-home and
   sends nothing. The test process is given the scratch home as user.home,
   and APPDATA and XDG_CONFIG_HOME inside it, because on Windows and Linux
   R54's place is read from those variables first. Seen working on macOS; the
   other two legs are written from R54 and have not been run.

   `bb check` runs it before `test` and `test-tr`, the runs that use the real
   home, so a test that writes settings stops the gate before it reaches them.

   The root is an argument — bb.edn passes the folder it lives in — never
   the working directory. Plain Clojure: loadable by bb (the task) and by
   the JVM (the test suite, which pins these functions)."
  (:require [clojure.java.io :as io]))

(def seeded
  "What waits in each place. The settings differ from the application's
   starting ones (the update check apart: a seeded yes could send a request),
   and the layout is not one the application writes, so any save over it
   shows."
  (str "{:theme :dark\n"
       " :language \"es\"\n"
       " :template \"{name}-part-{index}\"\n"
       " :mode :size\n"
       " :rows 12345\n"
       " :size-bytes 7777777\n"
       " :advanced-open? true\n"
       " :excel-safe? false\n"
       " :output-base \"/seeded/output\"\n"
       " :window {:x 1.0, :y 2.0, :width 800.0, :height 600.0}\n"
       " :check-updates-on-start? false}\n"))

(defn home-dir
  "The scratch home of this checkout."
  [root]
  (str (io/file root "target" "test-home")))

(defn settings-places
  "R54's place on macOS, on Windows and on Linux, each inside the scratch
   home."
  [home]
  [(io/file home "Library" "Application Support" "CSV Cleaver" "settings.edn")
   (io/file home "AppData" "Roaming" "CSV Cleaver" "settings.edn")
   (io/file home ".config" "csv-cleaver" "settings.edn")])

(defn environment
  "What the test process is given besides user.home: the two variables that
   R54's Windows and Linux places are read from."
  [home]
  {"APPDATA"         (str (io/file home "AppData" "Roaming"))
   "XDG_CONFIG_HOME" (str (io/file home ".config"))})

(defn suite-command
  "The suite as `bb test` runs it, with its home moved: -J hands the option
   to the JVM that runs the tests."
  [home]
  ["clojure" (str "-J-Duser.home=" home) "-M:test"])

(defn seed!
  "Writes the seeded file into every place, over whatever an earlier run
   left there."
  [home]
  (doseq [^java.io.File place (settings-places home)]
    (.mkdirs (.getParentFile place))
    (spit place seeded)))

(defn changes
  "One line for every place whose file is no longer the seeded one."
  [home]
  (vec (for [^java.io.File place (settings-places home)
             :when (not (and (.isFile place) (= seeded (slurp place))))]
         (str (if (.isFile place) "rewritten: " "gone: ") place))))

(defn run-process
  "Runs the command in dir with extra-env added to the environment, its
   output going straight to this process's own; returns the exit code."
  [dir extra-env command]
  (let [pb (ProcessBuilder. ^java.util.List (vec command))]
    (.directory pb (java.io.File. ^String dir))
    (.putAll (.environment pb) ^java.util.Map extra-env)
    (.inheritIO pb)
    (.waitFor (.start pb))))

(def ^:private settings-written 1)

(defn run
  "The command: returns the exit code — the suite's own, or a failure when
   the run wrote to a seeded settings file. `runner` is a function of
   [dir extra-env command] returning an exit code (a real process by
   default; injected by the tests)."
  ([root] (run root run-process))
  ([root runner]
   (let [home (home-dir root)]
     (seed! home)
     (println (str "test-home: the whole suite, its home at " home))
     (let [exit  (runner root (environment home) (suite-command home))
           found (changes home)]
       (cond
         (seq found)
         (do (println "test-home: FAILED — the test run wrote to the settings a user keeps (R54):")
             (doseq [line found] (println (str "  " line)))
             (println "  A test must not save settings for real, nor register the application's shutdown hook. See dev/test_home.clj.")
             (if (zero? exit) settings-written exit))

         (zero? exit)
         (do (println "test-home: the suite passed and left the seeded settings alone")
             0)

         :else
         (do (println (str "test-home: the suite failed, exit status " exit "; the seeded settings were left alone"))
             exit))))))
