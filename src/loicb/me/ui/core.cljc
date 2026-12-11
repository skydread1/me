(ns loicb.me.ui.core
  "Portfolio SPA entry point — dispatch-of effect pattern.

   dispatch-of creates a dispatch function that routes effect maps:
   - :db applies a pure state updater, and skips the render when it returns
     its input
   - :history pushes the URL with pushState
   - :animate applies a state updater every tick-ms until it returns its input
   - :theme :toggle switches between dark and light mode
   - :copy writes text to the clipboard, then dispatches :then, or :else when
     the browser cannot copy
   - :toast shows a message for toast-ms
   - :navigate leaves the page for a URL, such as a mailto: link

   No server communication. All data embedded at compile time."
  (:require #?(:cljs [replicant.dom :as r])
            [loicb.me.ui.core.db :as db]
            #?(:cljs [loicb.me.ui.core.views :as views])
            [loicb.me.ui.core.history :as history]))

(def root-key :app/me)

#?(:cljs (defonce app-db (atom {root-key db/initial-db})))

;;=============================================================================
;; Scroll
;;=============================================================================

(def scroll-keys [:view :tag-filters :selected-slug])

(defn should-scroll-top?
  "Check if navigation warrants scrolling to top."
  [old-state new-state]
  (not= (select-keys old-state scroll-keys)
        (select-keys new-state scroll-keys)))

^:rct/test
(comment
  (should-scroll-top? {:view :home :tag-filters #{} :selected-slug nil}
                      {:view :detail :tag-filters #{} :selected-slug "x"})
  ;=> true

  (should-scroll-top? {:view :home :tag-filters #{} :selected-slug nil}
                      {:view :home :tag-filters #{} :selected-slug nil})
  ;=> false

  (should-scroll-top? {:view :home :tag-filters #{} :selected-slug nil}
                      {:view :home :tag-filters #{"clojure"} :selected-slug nil})
  ;=> true
  )

;;=============================================================================
;; Theme
;;=============================================================================

#?(:cljs
   (defn toggle-theme!
     "Toggle dark/light theme. Persists to localStorage."
     []
     (let [body      (.-body js/document)
           current   (.getAttribute body "data-theme")
           new-theme (if (= current "dark") "light" "dark")]
       (.setAttribute body "data-theme" new-theme)
       (js/localStorage.setItem "theme" new-theme)
       (swap! app-db identity))))

#?(:cljs
   (defn init-theme!
     "Resolve and apply the initial theme.
      Priority: saved choice in localStorage > OS prefers-color-scheme.
      Also subscribes to live OS-theme changes for users who haven't picked one."
     []
     (let [body          (.-body js/document)
           saved         (js/localStorage.getItem "theme")
           os-dark-mql   (.matchMedia js/window "(prefers-color-scheme: dark)")
           prefers-dark? (.-matches os-dark-mql)
           theme         (or saved (when prefers-dark? "dark"))]
       (when theme
         (.setAttribute body "data-theme" theme))
       (.addEventListener os-dark-mql "change"
                          (fn [^js e]
                            (when-not (js/localStorage.getItem "theme")
                              (.setAttribute body "data-theme"
                                             (if (.-matches e) "dark" "light"))))))))

;;=============================================================================
;; Dispatch
;;=============================================================================

(def effect-order
  "Execution order for effect types.
   :db runs first, so :history sees the updated state.
   :history runs next, so the URL reflects the state after :db.
   :animate runs after :db, so its ticks start from the state after :db.
   :navigate runs last, because the browser leaves the page."
  [:db :history :animate :theme :copy :toast :navigate])

(def tick-ms 16)

(def toast-ms 2000)

(defn settle
  "Apply db updater f until it returns its input."
  [f db]
  (let [next-db (f db)]
    (if (identical? next-db db)
      db
      (recur f next-db))))

^:rct/test
(comment
  (settle #(if (< % 3) (inc %) %) 0) ;=> 3
  )

#?(:cljs
   (defn dispatch-of
     "Create a stable dispatch function that routes effect maps.
      Returns a single closure with a self-reference via volatile.
      Effects execute in `effect-order`, not map iteration order."
     [app-db root-key]
     (let [self        (volatile! nil)
           timer       (volatile! nil)
           toast-timer (volatile! nil)
           update-db! (fn [f]
                        (let [db      (get @app-db root-key)
                              next-db (f db)]
                          (when-not (identical? db next-db)
                            (swap! app-db assoc root-key next-db))))
           tick! (fn tick! [f]
                   (when (update-db! f)
                     (vreset! timer (js/setTimeout #(tick! f) tick-ms))))
           dispatch!
           (fn [effects]
             (doseq [type effect-order
                     :let [effect-def (get effects type)]
                     :when (some? effect-def)]
               (case type
                 :db      (update-db! effect-def)
                 :history (history/push-state! (get @app-db root-key))
                 :animate (do (js/clearTimeout @timer)
                              (if (.-matches (js/matchMedia "(prefers-reduced-motion: reduce)"))
                                (swap! app-db update root-key (partial settle effect-def))
                                (tick! effect-def)))
                 :theme    (toggle-theme!)
                 :copy     (let [{:keys [text then else]} effect-def
                                 ^js clipboard (.-clipboard js/navigator)]
                             (if clipboard
                               (.then (.writeText clipboard text)
                                      (fn [_] (@self then))
                                      (fn [_] (@self else)))
                               (@self else)))
                 :toast    (do (js/clearTimeout @toast-timer)
                               (@self {:db #(assoc % :toast effect-def)})
                               (vreset! toast-timer
                                        (js/setTimeout #(@self {:db (fn [d] (dissoc d :toast))}) toast-ms)))
                 :navigate (set! (.-location js/window) effect-def))))]
       (vreset! self dispatch!)
       dispatch!)))

#?(:cljs (def dispatch! (dispatch-of app-db root-key)))

#?(:cljs
   (defn ^:export render!
     "Trigger re-render after hot reload."
     []
     (swap! app-db identity)))

;;=============================================================================
;; Rendering
;;=============================================================================

#?(:cljs
   (add-watch app-db :render
              (fn [_ _ old-state new-state]
                (let [old-db (root-key old-state)
                      new-db (root-key new-state)]
                  (when-let [el (js/document.getElementById "app")]
                    (r/render el (views/app-view
                                  {:loicb.me.ui.core.views/db        new-db
                                   :loicb.me.ui.core.views/dispatch! dispatch!})))
                  (set! (.-title js/document) (db/document-title new-db))
                  (when (should-scroll-top? old-db new-db)
                    (js/window.scrollTo 0 0))))))

;;=============================================================================
;; Scroll tracking
;;=============================================================================

#?(:cljs
   (defn on-scroll
     "Measure the headings of the post on screen, and dispatch them to
      db/track-heading."
     []
     (let [tops    (->> (.querySelectorAll js/document ".markdown-content :is(h2, h3)[id]")
                        array-seq
                        (mapv (fn [el] [(.-id el) (.-top (.getBoundingClientRect el))])))
           at-end? (and (pos? js/window.scrollY)
                        (>= (+ js/window.scrollY js/window.innerHeight)
                            (- (.. js/document -documentElement -scrollHeight) 1)))]
       (dispatch! {:db #(db/track-heading % tops at-end?)}))))

;;=============================================================================
;; Navigation
;;=============================================================================

#?(:cljs
   (defn on-popstate
     "Handle browser back/forward. Parses URL and dispatches state change."
     [parsed]
     (let [{:keys [view slug tags]} parsed]
       (case view
         :home   (dispatch! {:db (fn [d] (assoc d :view :home :tag-filters (or tags #{}) :selected-slug nil))})
         :detail (dispatch! {:db (fn [d] (db/select-post d slug))})
         :page   (dispatch! {:db #(db/go-page % slug) :animate db/reveal-page})
         nil))))

#?(:cljs
   (defn init-from-url!
     "Initialize state from current URL path."
     []
     (when-let [parsed (history/path->state (history/current-path))]
       (on-popstate parsed)
       (history/replace-state! (get @app-db root-key)))))

;;=============================================================================
;; Initialization
;;=============================================================================

#?(:cljs
   (defn ^:export init!
     []
     (init-theme!)
     (init-from-url!)
     (swap! app-db identity)))

#?(:cljs (defonce _popstate (.addEventListener js/window "popstate" (partial history/on-popstate! on-popstate))))
#?(:cljs (defonce _scroll (.addEventListener js/window "scroll" #(on-scroll) #js {:passive true})))
#?(:cljs (defonce _init (init!)))
