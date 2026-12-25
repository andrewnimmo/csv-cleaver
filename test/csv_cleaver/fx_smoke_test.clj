(ns csv-cleaver.fx-smoke-test
  "Builds the real JavaFX object graph from each view description.

   The pure view tests prove the descriptions say the right thing; they cannot
   prove cljfx can turn them into widgets. A misspelled property — :text-overun
   for :text-overrun, :prompt for :prompt-text — is invisible to a test that
   only reads maps, and shows up as an exception the first time a user reaches
   that screen. These tests are the ones that catch it.

   They need a JavaFX toolkit. On a headless CI machine run them under xvfb."
  (:require
   [cljfx.api :as fx]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [csv-cleaver.app :as app]
   [csv-cleaver.branding :as branding]
   [csv-cleaver.desktop]
   [csv-cleaver.i18n :as i18n]
   [csv-cleaver.macos]
   [csv-cleaver.naming :as naming]
   [csv-cleaver.scan :as scan]
   [csv-cleaver.state :as state]
   [csv-cleaver.test-util :as tu]
   [csv-cleaver.view :as view])
  (:import
   (java.io File)
   (javafx.scene Node Scene)
   (javafx.scene.control ButtonBase)
   (javafx.stage Stage)))

(defn materialise
  "Build `description` into live JavaFX objects on the FX thread and return the
   root instance."
  [description]
  (let [component @(fx/on-fx-thread (fx/create-component description))]
    (fx/instance component)))

(defn- ready-state [dir & [content]]
  (-> state/initial
      (state/apply-event
       {:event/type ::state/scan-succeeded
        :survey (scan/survey (tu/write-file dir "people.csv"
                                            (or content "id,name\n1,Ann\n2,Bob\n3,Cy\n")))})
      (assoc :rows-text "2")))

(deftest ^:fx every-screen-builds-real-widgets
  (tu/with-temp-dir [dir]
    (let [ready (ready-state dir)
          screens
          {"empty"        state/initial
           "dragging"     (assoc state/initial :drag-over? true)
           "error"        (assoc state/initial :error "Nope.")
           "scanning"     (assoc state/initial :phase :scanning
                                 :file (File. "big.csv") :scan-rows 40000)
           "ready"        ready
           "damaged"      (ready-state dir "a,b,c\n1,2,3\n4,5\n")
           "by size"      (assoc ready :mode :bytes)
           "bad number"   (assoc ready :rows-text "abc")
           "advanced"     (assoc ready :advanced-open? true)
           "bad pattern"  (assoc ready :advanced-open? true :template "{name}")
           "splitting"    (assoc ready :phase :splitting
                                 :progress {:rows-done 2 :files-done 1
                                            :current-name "people_0002.csv"
                                            :elapsed-ms 3000})
           "done"         (assoc ready :phase :ready
                                 :result {:files [:a :b] :elapsed-ms 6432
                                          :written [{:file (File. "people_0001.csv") :rows 2}]})
           "details open" (assoc ready :phase :ready :details-open? true
                                 :result {:files [:a] :elapsed-ms 10
                                          :written [{:file (File. "people_0001.csv") :rows 2}]})
           "cancelled"    (assoc ready :phase :ready
                                 :result {:files [] :cancelled? true :written []})
           "name clash"   (assoc ready :dialog :collisions
                                 :collisions (mapv #(File. dir (format "people_%04d.csv" %))
                                                   (range 1 7)))}]
      (doseq [[label screen] screens]
        (testing label
          (is (instance? Node (materialise (view/content screen)))))))))

(defn- laid-out-in-window
  "Materialise `description` at the window's own size with CSS applied and
   layout run, and hand the root to `f` on the FX thread. Unlike `laid-out`
   below — whose deliberately roomy scene exists so every control has a skin
   to read text from — this one reproduces the squeeze: real window size, in
   a shown (invisible, parked off-screen) window, as dev/shots.clj renders."
  [description f]
  @(fx/on-fx-thread
    (let [node  (fx/instance (fx/create-component description))
          stage (doto (Stage.)
                  (.setScene (Scene. node 720.0 660.0))
                  (.setOpacity 0.0)
                  (.setX -30000.0)
                  (.show))]
      (try
        (.applyCss ^Node node)
        (.layout node)
        (f node)
        (finally (.hide stage))))))

(deftest ^:fx no-button-surrenders-its-label
  ;; The file card's Change… button rendered as "Chang…": when its header row
  ;; ran short, the HBox shrank the button below its preferred width and the
  ;; label ellipsized. The path beside it may give way — it knows how to — a
  ;; control's label may not, because a button that does not say what it does
  ;; is not a control. Every button on every screen, laid out at the window's
  ;; own size, must get at least the width it asked for.
  ;;
  ;; The file lives in a deliberately deep folder. The squeeze only happens
  ;; when the path label's preferred width overflows the row, and a system
  ;; temp path is not reliably long enough — the first version of this test
  ;; passed with the fix removed, which is exactly the green-while-guarding-
  ;; nothing failure dev/mutations.edn exists to catch, and it did.
  (tu/with-temp-dir [shallow]
    (let [dir   (doto (File. shallow
                             (str/join File/separator
                                       (repeat 6 "a-longer-folder-name")))
                  .mkdirs)
          ready (ready-state dir)
          screens
          {"ready"      ready
           "damaged"    (ready-state dir "a,b,c\n1,2,3\n4,5\n")
           "advanced"   (assoc ready :advanced-open? true)
           "done"       (assoc ready :phase :ready
                               :result {:files [:a :b] :elapsed-ms 6432
                                        :written [{:file (File. "people_0001.csv")
                                                   :rows 2}]})
           "name clash" (assoc ready :dialog :collisions
                               :collisions (mapv #(File. dir (str "people_000" % ".csv"))
                                                 (range 1 7)))}]
      (doseq [[label screen] screens]
        (testing label
          (laid-out-in-window
           (view/content screen)
           (fn [^Node root]
             (let [buttons (filter #(and (instance? ButtonBase %)
                                         (.isVisible ^Node %)
                                         (.isManaged ^Node %))
                                   (.lookupAll root ".button"))]
               (is (seq buttons))
               (doseq [^ButtonBase b buttons]
                 (is (>= (+ (.getWidth b) 0.5) (.prefWidth b -1.0))
                     (str "'" (.getText b) "' is squeezed below the width "
                          "its label needs")))))))))))

(deftest ^:fx the-stylesheet-is-on-the-classpath-and-loads
  (testing "a missing stylesheet leaves the window unstyled rather than
            failing, so assert it is genuinely found"
    (let [sheets (branding/stylesheets)]
      (is (seq sheets))
      (is (some #(re-find #"app\.css$" %) sheets))
      (is (some? (slurp (first sheets)))))))

(deftest ^:fx dragging-does-not-destroy-the-theme
  (testing "the regression that made the whole window lose its colours: cljfx
            replaces the style-class list when it changes, and JavaFX had put
            \"root\" in that same list, so the first drag deleted it"
    @(fx/on-fx-thread
      (let [idle     (:scene (view/root state/initial))
            dragging (:scene (view/root (assoc state/initial :drag-over? true)))
            classes  (fn [component]
                       (set (.getStyleClass (.getRoot ^javafx.scene.Scene
                                             (fx/instance component)))))
            c0       (fx/create-component idle)
            c1       (fx/advance-component c0 dragging)
            c2       (fx/advance-component c1 idle)]
        (is (contains? (classes c0) "root") "before the drag")
        (is (contains? (classes c1) "root") "during it")
        (is (contains? (classes c2) "root") "and after it")))))

(deftest ^:fx the-scene-accepts-the-stylesheets
  (let [scene (materialise {:fx/type     :scene
                            :stylesheets (branding/stylesheets)
                            :root        (view/content state/initial)})]
    (is (pos? (count (.getStylesheets scene))))))

(deftest ^:fx every-language-builds-real-widgets
  (testing "a translation long enough to break a layout, or a missing plural
            form, only shows up once the widgets exist"
    (tu/with-temp-dir [dir]
      (doseq [tag i18n/supported]
        (testing tag
          (let [translated (state/with-language (ready-state dir) tag)]
            (is (instance? Node (materialise (view/content translated))))
            (is (instance? Node (materialise (view/content (assoc translated :dialog :about)))))
            (is (instance? Node (materialise (view/content (assoc translated :dialog :help)))))))))))

;; ── Text that never made it into a translation ──────────────────────────────

(defn laid-out
  "A materialised screen, in a scene and through a layout pass, so that skins
   exist and every control reports the size and text it really has."
  ^javafx.scene.Parent [description]
  (let [root (materialise description)]
    @(fx/on-fx-thread
      (javafx.scene.Scene. root 1100 950)
      (doto ^javafx.scene.Parent root (.applyCss) (.layout)))
    root))

(defn every-string
  "Every string the window shows, including the contents of pickers — which is
   where the untranslated one was hiding, since a Labeled walk never sees the
   items of a ChoiceBox."
  [root]
  (let [acc (atom [])]
    (letfn [(visit [x]
              (when (instance? javafx.scene.control.Labeled x)
                (some->> (.getText ^javafx.scene.control.Labeled x) (swap! acc conj)))
              (when (instance? javafx.scene.control.TextInputControl x)
                (some->> (.getText ^javafx.scene.control.TextInputControl x)
                         (swap! acc conj)))
              (when (instance? javafx.scene.control.ChoiceBox x)
                (swap! acc into (map str (.getItems ^javafx.scene.control.ChoiceBox x)))
                (some->> (.getValue ^javafx.scene.control.ChoiceBox x) str (swap! acc conj)))
              (when (instance? javafx.scene.control.ScrollPane x)
                (some-> (.getContent ^javafx.scene.control.ScrollPane x) visit))
              (when (instance? javafx.scene.Parent x)
                (doseq [c (.getChildrenUnmodifiable ^javafx.scene.Parent x)] (visit c))))]
      (visit root))
    (distinct @acc)))

(defn may-be-identical-to-english?
  "Whether a string is allowed to read the same in every language.

   Rules rather than a list of strings. A list is where the next untranslated
   label would be quietly parked, which is the thing this test exists to find.
   Each clause is a reason something genuinely has no translation: it is not
   words, it is the name of a thing rather than a word, or it came out of the
   user's own file."
  [^File file content s]
  (or (str/blank? s)
      ;; Digits and punctuation, and the single-character icon buttons.
      (not (re-find #"\p{L}" s))
      (<= (count (str/trim s)) 1)
      ;; "UTF-8" is not an English word, and translating it would name an
      ;; encoding that does not exist.
      (some #(= s %) (rest state/selectable-charsets))
      ;; The file the user chose, and where it lives.
      (str/includes? s (.getName file))
      (str/includes? s (.getAbsolutePath (.getParentFile file)))
      ;; The output name pattern is a pattern, not prose.
      (str/includes? s naming/default-template)
      ;; Anything whose every word came out of the file being split — the
      ;; preview of the first rows is the user's data, not our wording.
      (every? #(str/includes? content %) (re-seq #"\p{L}+" s))))

(defn phrase-of?
  "Whether `s` could have been produced by one of `tag`'s own translations.

   This is the question that actually matters, and it took two wrong answers to
   get to. Looking for text that matches English flags 25 bytes in Spanish and
   Text: UTF-8 in German, both of which are exactly what those languages really
   say. What distinguishes a leak is not that the words match English but that
   they came from nowhere: no phrase in that language's own bundle can produce
   them.

   Placeholders are matched loosely, so a template ending in bytes accepts a
   rendering ending in bytes.

   Templates that are nothing but a placeholder are excluded, and that omission
   is the whole reason this docstring is long. :preset/plain is \"{0}\", which
   became the pattern .* and therefore vouched for every string in the window —
   so the test passed while three deliberately untranslated labels sat in front
   of it. It was a precise-looking test that accepted anything, and only
   breaking the code on purpose showed it up."
  [tag s]
  (let [words-of   (fn [template] (str/split (str template) #"\{\d+\}" -1))
        pattern-of (fn [template]
                     (->> (words-of template)
                          (map #(java.util.regex.Pattern/quote %))
                          (str/join ".*")
                          (str "(?s)")
                          (re-pattern)))]
    (boolean (some #(and (some (complement str/blank?) (words-of %))
                         (re-matches (pattern-of %) s))
                   (vals (:strings (i18n/context tag)))))))

(deftest ^:fx a-phrase-check-that-accepts-everything-would-hide-everything
  (testing "the guard on the guard. :preset/plain is \"{0}\", and taken as a
            pattern it matches any string at all — which silently turned the
            whole sweep into a test that could not fail."
    (is (not (phrase-of? "es" "Detected"))
        "a string no Spanish phrase can produce")
    (is (not (phrase-of? "es" "Split into")))
    (is (phrase-of? "es" "25 bytes") "Spanish really does say bytes")
    (is (phrase-of? "de" "Text: UTF-8") "and German really does say Text")))

(deftest ^:fx no-english-survives-into-a-translated-window
  (testing "the encoding picker offered \"Detected\" in every language, because
            its items were a plain vector of strings while the separator picker
            translated its own. A walk over labels never saw it: the text was in
            the items of a ChoiceBox, not in any Labeled.

            So this compares whole windows rather than checking a list of
            controls somebody remembered to add."
    (tu/with-temp-dir [dir]
      ;; Advanced open: the pickers live behind it, and the untranslated string
      ;; was inside one of them.
      (let [content "id,name\n1,Ann\n2,Bob\n3,Cy\n"
            state   (assoc (ready-state dir) :advanced-open? true)
            ^File file (get-in state [:survey :file])
            english (set (every-string (laid-out (view/content
                                                  (state/with-language state "en")))))]
        (doseq [tag (remove #{"en"} i18n/supported)]
          (testing tag
            (let [translated (state/with-language state tag)
                  leaked     (->> (every-string (laid-out (view/content translated)))
                                  (filter english)
                                  (remove #(may-be-identical-to-english? file content %))
                                  (remove #(phrase-of? tag %))
                                  (distinct)
                                  (sort))]
              (is (empty? leaked)
                  (str tag " shows English: " (pr-str leaked))))))))))

(deftest ^:fx the-english-comparison-is-not-empty
  (testing "a sweep that collects nothing finds nothing wrong with everything.
            This nearly happened: an earlier version walked children only, never
            reached inside the ScrollPane, and reported a perfectly clean window
            with no text in it at all."
    (tu/with-temp-dir [dir]
      (let [strings (every-string
                     (laid-out (view/content (assoc (ready-state dir)
                                                    :advanced-open? true))))]
        (is (< 20 (count strings))
            "the whole ready screen is more than twenty strings")
        (is (some #{"UTF-8"} strings)
            "including the items inside a picker, which is where the
             untranslated string was and where a Labeled-only walk stops")
        (is (some #{naming/default-template} strings)
            "and the name pattern, which lives behind Advanced")))))

(deftest ^:fx a-picker-keeps-its-width-when-the-language-changes
  (testing "left to size themselves, the Advanced pickers measured their widest
            item when the skin was built and never again. Building each language
            fresh does not show this — every one measures correctly on its own.
            It only appears when one live window changes language, which is what
            a user does and what this test does."
    (tu/with-temp-dir [dir]
      (let [opts    {:fx.opt/map-event-handler (fn [_])}
            state   (assoc (ready-state dir) :advanced-open? true)
            choice-widths
            (fn [root]
              (let [acc (atom [])]
                (letfn [(visit [x]
                          (when (instance? javafx.scene.control.ChoiceBox x)
                            (swap! acc conj (.getWidth ^javafx.scene.control.ChoiceBox x)))
                          (when (instance? javafx.scene.control.ScrollPane x)
                            (some-> (.getContent ^javafx.scene.control.ScrollPane x) visit))
                          (when (instance? javafx.scene.Parent x)
                            (doseq [c (.getChildrenUnmodifiable ^javafx.scene.Parent x)]
                              (visit c))))]
                  (visit root))
                @acc))]
        @(fx/on-fx-thread
          (let [start (state/with-language state "en")
                built (fx/create-component (view/content start) opts)]
            (javafx.scene.Scene. ^javafx.scene.Parent (fx/instance built) 1100 950)
            (doto ^javafx.scene.Parent (fx/instance built) (.applyCss) (.layout))
            (let [before (choice-widths (fx/instance built))]
              (is (seq before) "there are pickers to measure")
              (doseq [tag (remove #{"en"} i18n/supported)]
                (let [changed (state/with-language start tag)
                      updated (fx/advance-component built (view/content changed) opts)]
                  (doto ^javafx.scene.Parent (fx/instance updated) (.applyCss) (.layout))
                  (is (= before (choice-widths (fx/instance updated)))
                      (str "changing to " tag " changed a picker's width")))))))))))

(deftest ^:fx the-window-geometry-is-read-from-the-real-stage
  (testing "R55/R58: position and size are gathered at close from the live
            Stage. Tested against a real one — never shown — because the getters
            are exactly the kind of wiring a rename breaks silently."
    (let [stage @(fx/on-fx-thread
                  (doto (javafx.stage.Stage.)
                    (.setX 40.0) (.setY 60.0)
                    (.setWidth 800.0) (.setHeight 700.0)))
          saved ((requiring-resolve 'csv-cleaver.app/session-settings)
                 state/initial stage)]
      (is (= {:x 40.0 :y 60.0 :width 800.0 :height 700.0} (:window saved)))
      (testing "and what was saved is what the next window asks for"
        (is (= {:x 40.0 :y 60.0 :width 800.0 :height 700.0}
               (view/remembered-window (:window saved))))))))

(deftest ^:fx a-dialog-never-outgrows-the-window
  (testing "a resized window could be made smaller than the About card, which
            then overflowed it on every side. The card now caps its width and
            scrolls its middle, so however small the window, the card fits and
            Close stays reachable."
    (tu/with-temp-dir [dir]
      (doseq [dialog [:about :help]
              [w h]  [[420 320] [1000 900]]]
        (let [st   (assoc (ready-state dir) :dialog dialog)
              root (fx/instance (fx/create-component
                                 {:fx/type :stack-pane
                                  :stylesheets (branding/stylesheets)
                                  :children [(view/content st)]}
                                 {:fx.opt/map-event-handler (fn [_])}))]
          @(fx/on-fx-thread
            (javafx.scene.Scene. ^javafx.scene.Parent root (double w) (double h))
            (doto ^javafx.scene.Parent root (.applyCss) (.layout)))
          ;; layoutBounds, not boundsInLocal: the latter includes the card's
          ;; drop shadow, which is meant to bleed past the card. The first
          ;; version of this test measured the shadow and failed a fix that
          ;; was working.
          (let [card (.lookup ^javafx.scene.Parent root ".dialog-card")]
            (is (some? card) (str (name dialog) " " w "x" h))
            (is (<= (.getWidth (.getLayoutBounds card)) (- w 16))
                (str (name dialog) " card wider than a " w "px window allows"))
            (is (<= (.getHeight (.getLayoutBounds card)) (- h 16))
                (str (name dialog) " card taller than a " h "px window allows"))))))))

(deftest ^:fx the-scene-itself-listens-for-modifier-keys
  (testing "key events only reach nodes that have focus, and the root pane
            never does — tracking there was tracking nothing. The scene is
            where events from any focused child bubble to, so the handlers
            must sit on the scene. This drives a real KeyEvent through the
            real scene built by view/root."
    (let [seen  (atom [])
          scene-desc (:scene (view/root state/initial))
          scene @(fx/on-fx-thread
                  (fx/instance
                   (fx/create-component scene-desc
                                        {:fx.opt/map-event-handler
                                         (fn [e] (swap! seen conj (:event/type e)))})))]
      (is (instance? javafx.scene.Scene scene))
      @(fx/on-fx-thread
        (javafx.event.Event/fireEvent
         scene
         (javafx.scene.input.KeyEvent.
          javafx.scene.input.KeyEvent/KEY_PRESSED
          "" "" javafx.scene.input.KeyCode/ALT false false true false)))
      (is (some #{:csv-cleaver.view/modifier-keys} @seen)
          "the scene handler fired for a key event"))))

(deftest ^:fx the-about-item-really-sits-in-the-macos-application-menu
  ;; The claim this test guards was once made falsely, so it holds the ground
  ;; truth: the title is read back FROM AppKit, and the click is dispatched BY
  ;; AppKit (performActionForItemAtIndex:), not by calling our handler.
  (if-not (= :mac (csv-cleaver.desktop/os))
    (println "skipped: the macOS application menu only exists on macOS")
    (do
      (reset! app/*state state/initial)
      (testing "installed, and titled in the window's language"
        (is (true? @(fx/on-fx-thread (app/install-native-about!))))
        (is (= "About CSV Cleaver"
               @(fx/on-fx-thread (csv-cleaver.macos/about-item-title)))
            "AppKit's own answer, not our intention"))
      (testing "a language change retitles the native item"
        (reset! app/*state (state/with-language state/initial "es"))
        @(fx/on-fx-thread (app/install-native-about!))
        (is (= "Acerca de CSV Cleaver"
               @(fx/on-fx-thread (csv-cleaver.macos/about-item-title)))))
      (testing "AppKit's click dispatch opens the About overlay"
        (reset! app/*state state/initial)
        @(fx/on-fx-thread (app/install-native-about!))
        (is (true? @(fx/on-fx-thread (csv-cleaver.macos/perform-about-item!))))
        (is (= :about (:dialog @app/*state))
            "the click travelled AppKit → ObjC target → JNA → dispatch")))))

(deftest ^:fx a-selected-pill-survives-a-real-click-sequence
  (testing "the previous guard consumed the press in a handler on the button —
            and a control's own behavior handlers run regardless of what a
            sibling handler consumes, so the running application still showed
            both pills off. This test fires the full press/release/click
            sequence at the real materialised pill, in a real scene: first
            with no guard, proving the sequence genuinely deselects (and that
            this test can fail); then with the scene filter, proving it
            cannot."
    (tu/with-temp-dir [dir]
      (letfn [(pills [^javafx.scene.Parent root]
                (->> (.lookupAll root ".toggle-button")
                     (filter #(some #{"left-pill" "right-pill" "center-pill"}
                                    (.getStyleClass ^javafx.scene.Node %)))
                     (filter #(.isSelected ^javafx.scene.control.ToggleButton %))))
              (click! [^javafx.scene.Node node]
                ;; Scene has no Stage here, so there are no screen
                ;; coordinates; zeros are fine — the button behavior reads
                ;; the target, not the geometry.
                (let [ev (fn [t]
                           (javafx.scene.input.MouseEvent.
                            t 3.0 3.0 0.0 0.0
                            javafx.scene.input.MouseButton/PRIMARY 1
                            false false false false true false false
                            true false false nil))]
                  (javafx.event.Event/fireEvent node (ev javafx.scene.input.MouseEvent/MOUSE_PRESSED))
                  (javafx.event.Event/fireEvent node (ev javafx.scene.input.MouseEvent/MOUSE_RELEASED))
                  (javafx.event.Event/fireEvent node (ev javafx.scene.input.MouseEvent/MOUSE_CLICKED))))]
        (let [build (fn [guard?]
                      @(fx/on-fx-thread
                        (let [root  (fx/instance
                                     (fx/create-component
                                      {:fx/type :stack-pane
                                       :stylesheets (branding/stylesheets)
                                       :children [(view/content (ready-state dir))]}
                                      {:fx.opt/map-event-handler (fn [_])}))
                              scene (javafx.scene.Scene. root 900 700)]
                          (when guard? (app/install-radio-pill-guard! scene))
                          (doto ^javafx.scene.Parent root (.applyCss) (.layout))
                          (let [pill ^javafx.scene.control.ToggleButton (first (pills root))]
                            (click! pill)
                            (.isSelected pill)))))]
          (is (false? (build false))
              "without the guard the sequence deselects — the test is armed")
          (is (true? (build true))
              "with the scene filter the selected pill cannot be clicked off"))))))

(deftest ^:fx the-platform-is-told-to-exit-only-after-the-window-has-closed
  (testing "The window's close button. JavaFX answers a close request by hiding
            the window once the application's own handler has had its say. Told
            to exit from inside that handler, JavaFX hides the window after its
            own shutdown and throws on its own thread (seen on the console on
            2026-12-25). So the session is saved at once, while the window can
            still be asked where it is (R57), and the platform is told to exit
            only when the window is no longer showing"
    (let [saved  (atom [])
          exits  (atom [])
          ^Stage stage @(fx/on-fx-thread
                         (doto (Stage.)
                           (.setScene (Scene. (javafx.scene.layout.StackPane.) 200.0 100.0))
                           (.show)))]
      (try
        ;; Neither the settings file nor the toolkit is touched: both are
        ;; stand-ins that note whether the window was still showing.
        (with-redefs [app/save-session!  (fn [] (swap! saved conj (.isShowing stage)))
                      app/exit-platform! (fn [] (swap! exits conj (.isShowing stage)))]
          @(fx/on-fx-thread
            (.setOnCloseRequest
             stage
             (reify javafx.event.EventHandler
               (handle [_ _]
                 (app/handle-event {:event/type ::view/close-requested}))))
            (javafx.event.Event/fireEvent
             stage
             (javafx.stage.WindowEvent. stage javafx.stage.WindowEvent/WINDOW_CLOSE_REQUEST)))
          ;; Whatever the handler left for later on the FX thread has run by
          ;; the time a task queued after it returns.
          @(fx/on-fx-thread nil))
        (is (= [true] @saved)
            "the session is saved once, while the window is still there")
        (is (= [false] @exits)
            "the platform is told to exit once, after the window has gone")
        (is (false? @(fx/on-fx-thread (.isShowing stage)))
            "and JavaFX did close the window")
        (finally @(fx/on-fx-thread (.hide stage)))))))
