(ns package-task
  "`bb package`: the native installer for this machine's platform.

   The task used to run `./package/build-mac.sh`, a path read against whatever
   folder bb was started in. Started anywhere but the repository's root it
   found nothing, and a second copy of the repository could only be built by
   changing folder first. Here the root is an argument, a full path, and the
   script is named by its full path under it: `bb --config <copy>/bb.edn
   package` builds that copy from anywhere.

   Plain Clojure, so that bb can run it and the JVM suite can test it
   (test/csv_cleaver/package_task_test.clj)."
  (:require
   [clojure.java.io :as io])
  (:import
   (java.io File)))

(defn script-name
  "The build script for a platform, by the JVM's os.name. As the task always
   chose: the macOS script on a Mac, the Linux one everywhere else. (A Windows
   build calls package\\build-windows.bat directly; see release.yml.)"
  [os-name]
  (if (contains? #{"Mac OS X" "macOS"} os-name) "build-mac.sh" "build-linux.sh"))

(defn script-path
  "The full path of the platform's build script under root."
  [root os-name]
  (str (io/file root "package" (script-name os-name))))

(defn run-process
  "Runs the command in dir, its output going straight to this process's own;
   returns the exit code."
  [dir command]
  (let [pb (ProcessBuilder. ^java.util.List (vec command))]
    (.directory pb (File. ^String dir))
    (.inheritIO pb)
    (.waitFor (.start pb))))

(def ^:private refused 2)

(defn run
  "The command: returns the build's own exit code, or a refusal when the root
   is not a full path or holds no build script. `runner` is a function of
   [dir command] returning an exit code (a real process by default; injected
   by the tests)."
  ([root] (run root (System/getProperty "os.name") run-process))
  ([root os-name runner]
   (let [script (script-path root os-name)]
     (cond
       (not (.isAbsolute (io/file root)))
       (do (println (str "package: REFUSED — the root must be a full path, not \"" root "\""))
           refused)

       (not (.isFile (io/file script)))
       (do (println (str "package: REFUSED — no build script at " script))
           refused)

       :else
       (do (println (str "package: " script))
           (runner root [script]))))))
