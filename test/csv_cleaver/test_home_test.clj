(ns csv-cleaver.test-home-test
  "The settings guard's wiring (dev/test_home.clj, `bb test-home`, its place
   in `bb check`).

   Whether the suite leaves a user's settings alone is seen by running the
   task. What is held here is everything around that run which could quietly
   stop it from meaning anything: a suite that runs in the real home after
   all, a place R54 names that is not watched, a rewritten file that counts
   as a pass, a verdict that is dropped, or a guard that has fallen out of
   the gate or runs after the damage.

   The expectations come from R54 (the three places, and the variables the
   Windows and Linux ones are read from), from the Clojure CLI's -J option,
   and from worked cases — not from the task's own output. Nothing here
   starts a process: the suite is a stand-in."
  (:require
   [clojure.java.io :as io]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [csv-cleaver.desktop :as desktop]
   [csv-cleaver.test-util :as tu]
   [test-home])
  (:import
   (java.io File)))

(def ^:private root
  "This checkout, found from this file's own place on the classpath, not from
   wherever the JVM happened to be started."
  (let [^File here (io/file (io/resource "csv_cleaver/test_home_test.clj"))]
    (-> here .getParentFile .getParentFile .getParentFile)))

(defn- project-file [& parts]
  (slurp (apply io/file root parts)))

(defn- r54-places
  "R54, written out: Application Support on macOS, %APPDATA% on Windows,
   $XDG_CONFIG_HOME on Linux — with the two variables pointed where a home
   folder conventionally keeps them."
  [home]
  [(io/file home "Library" "Application Support" "CSV Cleaver" "settings.edn")
   (io/file home "AppData" "Roaming" "CSV Cleaver" "settings.edn")
   (io/file home ".config" "csv-cleaver" "settings.edn")])

(defn- scratch-home [project]
  (io/file project "target" "test-home"))

(defn- run-with
  "Runs the task over `project` with `runner` standing in for the suite;
   returns [exit-code printed-text]."
  [project runner]
  (let [code (atom nil)
        out  (with-out-str (reset! code (test-home/run (str project) runner)))]
    [@code out]))

(deftest the-suite-is-given-a-home-of-its-own
  (testing "the scratch home is inside the project's target folder, and the
            JVM that runs the tests is told so: -J hands -Duser.home to it;
            the suite is the one `bb test` runs, through the :test alias"
    (is (= (io/file "/a/root" "target" "test-home")
           (io/file (test-home/home-dir "/a/root"))))
    (is (= ["clojure" "-J-Duser.home=/a/scratch/home" "-M:test"]
           (test-home/suite-command "/a/scratch/home")))))

(deftest windows-and-linux-read-their-place-from-a-variable
  (testing "R54: %APPDATA% on Windows, $XDG_CONFIG_HOME on Linux. Moving
            user.home alone would leave both pointing at the real home, so the
            test process is given both, inside the scratch home"
    (let [env (test-home/environment "/a/scratch/home")]
      (is (= #{"APPDATA" "XDG_CONFIG_HOME"} (set (keys env))))
      (is (= (io/file "/a/scratch/home" "AppData" "Roaming")
             (io/file (get env "APPDATA"))))
      (is (= (io/file "/a/scratch/home" ".config")
             (io/file (get env "XDG_CONFIG_HOME")))))))

(deftest every-place-r54-names-is-watched
  (testing "the three places, and each agrees with what the test process is
            given: the macOS one with where the application itself saves for
            that home, the other two with their variables"
    (let [home   "/a/scratch/home"
          env    (test-home/environment home)
          places (set (test-home/settings-places home))]
      (is (= (set (r54-places home)) places))
      (is (contains? places (desktop/prefs-file :mac home)))
      (is (contains? places (io/file (get env "APPDATA") "CSV Cleaver" "settings.edn")))
      (is (contains? places (io/file (get env "XDG_CONFIG_HOME") "csv-cleaver" "settings.edn"))))))

(deftest the-seeded-file-waits-in-every-place-when-the-suite-starts
  (tu/with-temp-dir [project]
    (let [seen   (atom nil)
          places (r54-places (scratch-home project))
          [code] (run-with project
                           (fn [_ _ _]
                             (reset! seen (mapv (fn [^File f] (when (.isFile f) (slurp f)))
                                                places))
                             0))]
      (is (= [test-home/seeded test-home/seeded test-home/seeded] @seen))
      (is (= 0 code) "and a suite that touches none of them passes"))))

(deftest the-suite-runs-in-the-root-with-the-scratch-home
  (tu/with-temp-dir [project]
    (let [calls (atom [])
          home  (scratch-home project)]
      (run-with project (fn [dir env command]
                          (swap! calls conj {:dir dir :env env :command command})
                          0))
      (is (= 1 (count @calls)) "the suite is run once")
      (let [{:keys [dir env command]} (first @calls)]
        (is (= (str project) dir) "in the root it was given, not the working directory")
        (is (= ["clojure" (str "-J-Duser.home=" home) "-M:test"] command))
        (is (= (io/file home "AppData" "Roaming") (io/file (get env "APPDATA"))))
        (is (= (io/file home ".config") (io/file (get env "XDG_CONFIG_HOME"))))))))

(deftest a-run-that-rewrites-settings-fails-though-every-test-passed
  (testing "the shutdown hook writes as the process ends, after the last
            assertion: the suite's own status is 0, and the task must still
            fail — whichever of the three places was written"
    (doseq [n [0 1 2]]
      (tu/with-temp-dir [project]
        (let [^File place (nth (r54-places (scratch-home project)) n)
              [code out]  (run-with project
                                    (fn [_ _ _] (spit place "{:theme :system}") 0))]
          (is (= 1 code))
          (is (str/includes? out "FAILED"))
          (is (str/includes? out (str "rewritten: " place))
              "it names the file that was written"))))))

(deftest a-run-that-removes-settings-fails-too
  (tu/with-temp-dir [project]
    (let [^File place (first (r54-places (scratch-home project)))
          [code out]  (run-with project (fn [_ _ _] (.delete place) 0))]
      (is (= 1 code))
      (is (str/includes? out (str "gone: " place))))))

(deftest the-suites-own-status-is-the-tasks
  (testing "a suite that fails, fails the task with its own status; one that
            passes and writes nothing, passes"
    (doseq [exit [0 1 7]]
      (tu/with-temp-dir [project]
        (let [[code out] (run-with project (fn [_ _ _] exit))]
          (is (= exit code))
          (is (not (str/includes? out "FAILED"))
              "nothing was written, and it does not say otherwise"))))))

(deftest a-failing-suite-that-also-wrote-settings-still-fails
  (tu/with-temp-dir [project]
    (let [^File place (first (r54-places (scratch-home project)))
          [code out]  (run-with project (fn [_ _ _] (spit place "{}") 7))]
      (is (= 7 code))
      (is (str/includes? out "FAILED")))))

(deftest what-an-earlier-run-left-does-not-decide-this-one
  (testing "a run that failed leaves its rewritten file behind; the next run
            starts from the seeded file again, or it would fail until
            somebody cleaned target by hand"
    (tu/with-temp-dir [project]
      (let [^File place (first (r54-places (scratch-home project)))]
        (.mkdirs (.getParentFile place))
        (spit place "{:theme :system}")
        (let [[code] (run-with project (fn [_ _ _] 0))]
          (is (= 0 code))
          (is (= test-home/seeded (slurp place))))))))

(deftest the-gate-runs-the-guard-before-the-runs-that-use-the-real-home
  (testing "`bb check` runs `test` and `test-tr` in the home of whoever runs
            it. The guard comes before both, so a test that writes settings
            stops the gate before it gets that far; and the task exits with
            the guard's own status"
    (let [bb      (project-file "bb.edn")
          depends (second (re-find #"(?s)\n  check\s*\{.*?:depends\s+\[([^\]]*)\]" bb))
          steps   (str/split (str/trim (str depends)) #"\s+")
          at      (fn [step] (.indexOf ^java.util.List steps step))]
      (is (some? depends) "the check task and its :depends were found")
      (is (<= 0 (at "test-home")) "the gate runs the guard")
      (is (<= 0 (at "test")))
      (is (<= 0 (at "test-tr")))
      (is (< (at "test-home") (at "test")))
      (is (< (at "test-home") (at "test-tr")))
      (is (re-find #"code \(test-home/run root\)\]\s+\(when-not \(zero\? code\) \(System/exit code\)\)" bb)
          "the task exits with the guard's own status when it is not zero"))))
