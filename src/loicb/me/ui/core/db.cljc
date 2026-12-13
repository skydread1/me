(ns ^:dev/always loicb.me.ui.core.db
  "Application db — pure db->db updater functions.

   State lives under :app/me in the app-db atom.
   Content (posts, projects, pages) is embedded at compile time
   by the content-data macro;
   ^:dev/always forces shadow to recompile every build so new/edited
   markdown in content/ is picked up without a cache bust."
  (:require [clojure.string :as str]
            [loicb.me.util :as util])
  #?(:cljs (:require-macros [loicb.me.build.md :as md]
                            [loicb.me.config :as config])))

(def content
  "Posts, projects and pages loaded at compile time (CLJS) or empty (CLJ for
   testing)."
  #?(:cljs (md/content-data)
     :clj  {:posts [] :projects [] :pages []}))

(def site
  "Site metadata loaded at compile time (CLJS) or defaults (CLJ for testing)."
  #?(:cljs (config/site-config)
     :clj  {:author           "Test"
            :title            ""
            :company          ""
            :company-url      ""
            :location         ""
            :bio              ""
            :years-experience 0
            :highlights       []
            :github           ""
            :linkedin         ""
            :email            []
            :footer           ""}))

(def app-version
  #?(:cljs (config/app-version) :clj "dev"))

(def initial-db
  (merge content
         {:view             :home
          :site             site
          :version          app-version
          :selected-slug    nil
          :tag-filters      #{}
          :search           ""
          :show-all-topics? false
          :page-shown       0
          :opened-pages     #{}}))

(defn project-tag?
  "Check if a tag is a project tag."
  [db tag]
  (boolean (some #(= tag (:tag %)) (:projects db))))

^:rct/test
(comment
  (project-tag? {:projects [{:tag "hibou"} {:tag "magic"}]} "hibou") ;=> true
  (project-tag? {:projects [{:tag "hibou"} {:tag "magic"}]} "clojure") ;=> false
  )

(defn active-project
  "The project whose tag is an active filter, if any."
  [db]
  (some #(when (contains? (:tag-filters db #{}) (:tag %)) %) (:projects db)))

^:rct/test
(comment
  (active-project {:projects    [{:tag "magic"} {:tag "hibou"}]
                   :tag-filters #{"hibou" "clojure"}})
  ;=> {:tag "hibou"}
  )

;;=============================================================================
;; Table of contents
;;=============================================================================

(defn extract-headings
  "Extract h2/h3 headings from markdown for table of contents.
   Returns [{:level 2 :text \"Section\" :id \"section\"} ...].
   Skips headings inside fenced code blocks."
  [md-content]
  (when (seq md-content)
    (let [no-code (str/replace md-content #"(?s)```.*?```" "")]
      (->> (str/split-lines no-code)
           (keep (fn [line]
                   (when-let [[_ hashes text] (re-matches #"(#{2,3})\s+(.*)" line)]
                     (let [clean (util/strip-inline-md text)]
                       {:level (count hashes)
                        :text  clean
                        :id    (util/slugify clean)}))))
           vec))))

^:rct/test
(comment
  (extract-headings "## Intro\nText\n### Details\nMore\n## Conclusion")
  ;=> [{:level 2 :text "Intro" :id "intro"}
  ;    {:level 3 :text "Details" :id "details"}
  ;    {:level 2 :text "Conclusion" :id "conclusion"}]

  (extract-headings "## Real heading\n```\n## Fake heading\n```\n## Another real")
  ;=> [{:level 2 :text "Real heading" :id "real-heading"}
  ;    {:level 2 :text "Another real" :id "another-real"}]

  (extract-headings nil)
  ;=> nil

  (extract-headings "")
  ;=> nil

  (extract-headings "No headings here")
  ;=> []
  )

(def ^:private heading-line-px
  "Distance from the viewport top, in px, that a heading passes to become
   active. Must be more than the 4rem scroll-margin-top in style.css."
  100)

(defn track-heading
  "Set :active-heading to the last heading above heading-line-px, or to the
   last heading at the page end. tops holds [id top-px] pairs in document order."
  [db tops at-end?]
  (let [id (if at-end?
             (first (peek tops))
             (->> tops
                  (take-while (fn [[_ top]] (<= top heading-line-px)))
                  last
                  first))]
    (if (or (not= :detail (:view db))
            (= id (:active-heading db)))
      db
      (assoc db :active-heading id))))

^:rct/test
(comment
  (def reading {:view :detail :active-heading "intro"})

  (:active-heading (track-heading reading [["intro" -400] ["usage" 80] ["end" 600]] false))
  ;=> "usage"

  (:active-heading (track-heading reading [["intro" -900] ["usage" -300] ["end" 600]] true))
  ;=> "end"

  (identical? reading (track-heading reading [["intro" 80] ["usage" 900]] false))
  ;=> true

  (identical? initial-db (track-heading initial-db [["intro" 80]] false))
  ;=> true
  )

;;=============================================================================
;; Tags and filtering
;;=============================================================================

(defn listed-posts
  "Posts shown in lists: all but the unlisted ones, which open only by URL."
  [db]
  (remove :unlisted (:posts db)))

^:rct/test
(comment
  (listed-posts {:posts [{:slug "a"} {:slug "b" :unlisted true}]})
  ;=> [{:slug "a"}]
  )

(defn topic-tags
  "Tags used by listed posts that are not project tags, sorted alphabetically."
  [db]
  (->> (listed-posts db)
       (mapcat :tags)
       distinct
       (remove #(project-tag? db %))
       sort
       vec))

^:rct/test
(comment
  (topic-tags {:posts    [{:tags ["web" "hibou"]}
                          {:tags ["clojure" "web"]}]
               :projects [{:tag "hibou"}]})
  ;=> ["clojure" "web"]
  )

(def collapsed-topic-count 5)

(defn topic-groups
  "Topic tags on each side of the More/Less button.
   :main holds the most used tags, most used first, plus the active ones while
   collapsed. :more holds the rest alphabetically, shown only when expanded."
  [db]
  (let [topics (topic-tags db)
        top    (->> topics
                    (sort-by (frequencies (mapcat :tags (listed-posts db))) >)
                    (take collapsed-topic-count))
        main   (cond-> (set top)
                 (not (:show-all-topics? db)) (into (:tag-filters db)))]
    {:main (vec (concat top (remove (set top) (filter main topics))))
     :more (filterv (complement main) topics)}))

^:rct/test
(comment
  (def many-topics
    {:posts       (conj (mapv (fn [t] {:tags [t]}) (map str "abcdefg"))
                        {:tags ["g"]} {:tags ["f"]} {:tags ["g"]})
     :tag-filters #{"e"}})

  (topic-groups many-topics)
  ;=> {:main ["g" "f" "a" "b" "c" "e"] :more ["d"]}

  (topic-groups (assoc many-topics :show-all-topics? true))
  ;=> {:main ["g" "f" "a" "b" "c"] :more ["d" "e"]}
  )

(defn toggle-topics
  "Expand or collapse the topic tags."
  [db]
  (update db :show-all-topics? not))

^:rct/test
(comment
  (:show-all-topics? (toggle-topics {:show-all-topics? false})) ;=> true
  )

(defn- search-words
  "Lowercase words of a search query."
  [query]
  (some-> query str/trim not-empty str/lower-case (str/split #"\s+")))

^:rct/test
(comment
  (search-words "  Replicant  Dispatch ") ;=> ["replicant" "dispatch"]
  (search-words "   ") ;=> nil
  )

(defn- matches-search?
  "True when every word appears in the title, tags, TLDR or content of post."
  [words {:keys [title tags md-content-short md-content]}]
  (let [text (str/lower-case (str/join " " (concat [title md-content-short md-content] tags)))]
    (every? #(str/includes? text %) words)))

^:rct/test
(comment
  (matches-search? ["replicant" "dispatch-of"] {:title "Replicant" :md-content "Uses dispatch-of."})
  ;=> true

  (matches-search? ["replicant" "magic"] {:title "Replicant" :md-content "Uses dispatch-of."})
  ;=> false
  )

(defn set-search
  "Set the search query of the article list."
  [db query]
  (assoc db :search query))

(defn filtered-posts
  "Listed posts matching ALL selected tags (AND logic) and every word of the
   search, sorted newest first."
  [db]
  (let [tags  (:tag-filters db)
        words (search-words (:search db))]
    (cond->> (listed-posts db)
      (seq tags)  (filter (fn [p] (every? (set (:tags p)) tags)))
      (seq words) (filter (partial matches-search? words))
      true        (sort-by :date #(compare %2 %1)))))

^:rct/test
(comment
  (filtered-posts {:posts [{:date "2026-02-20" :tags ["a" "b"]}
                           {:date "2026-02-18" :tags ["b"]}
                           {:date "2026-02-19" :tags ["a"]}]
                   :tag-filters #{"a"}})
  ;=>> [{:date "2026-02-20"} {:date "2026-02-19"}]

  (filtered-posts {:posts [{:date "2026-02-20" :tags ["a" "b"]}
                           {:date "2026-02-18" :tags ["b"]}
                           {:date "2026-02-19" :tags ["a"]}]
                   :tag-filters #{"a" "b"}})
  ;=>> [{:date "2026-02-20"}]

  (count (filtered-posts {:posts [{:tags ["a"]} {:tags ["b"]}]
                          :tag-filters #{}}))
  ;=> 2

  (filtered-posts {:posts [{:date "2026-02-20" :tags ["a"] :title "Replicant views"}
                           {:date "2026-02-19" :tags ["a"] :title "MAGIC"}
                           {:date "2026-02-18" :tags ["b"] :title "Replicant state"}]
                   :tag-filters #{"a"}
                   :search      "replicant"})
  ;=>> [{:title "Replicant views"}]
  )

(defn year-groups
  "Filtered posts grouped by year, newest first. The latest year is open, and
   every year is open while tag filters or a search are active."
  [db]
  (let [filtering? (boolean (or (seq (:tag-filters db)) (search-words (:search db))))]
    (->> (filtered-posts db)
         (partition-by #(subs (:date %) 0 4))
         (map-indexed (fn [i posts]
                        {:year  (subs (:date (first posts)) 0 4)
                         :posts posts
                         :open? (or filtering? (zero? i))})))))

^:rct/test
(comment
  (def dated-posts
    [{:date "2025-03-01" :tags ["a"]}
     {:date "2026-01-01" :tags ["b"]}
     {:date "2025-01-01" :tags ["b"]}])

  (year-groups {:posts dated-posts :tag-filters #{}})
  ;=>>
  [{:year "2026" :posts [{:date "2026-01-01"}] :open? true}
   {:year "2025" :posts [{:date "2025-03-01"} {:date "2025-01-01"}] :open? false}]

  (year-groups {:posts dated-posts :tag-filters #{"b"}})
  ;=>> [{:year "2026" :open? true}
  ;     {:year "2025" :posts [{:date "2025-01-01"}] :open? true}]

  (map :open? (year-groups {:posts       (map #(assoc % :title "Clojure") dated-posts)
                            :tag-filters #{}
                            :search      "clojure"}))
  ;=> [true true]
  )

(defn selected
  "The item of (k db), :posts or :pages, whose slug is the selected one."
  [db k]
  (when-let [slug (:selected-slug db)]
    (some #(when (= (:slug %) slug) %) (k db))))

^:rct/test
(comment
  (selected {:selected-slug "hello"
             :posts [{:slug "hello" :title "Hello"}
                     {:slug "world" :title "World"}]}
            :posts)
  ;=>> {:slug "hello" :title "Hello"}

  (selected {:selected-slug nil :posts []} :posts)
  ;=> nil
  )

(defn document-title
  "Browser tab title for the current view."
  [db]
  (util/page-title (get-in db [:site :author])
                   (case (:view db)
                     :detail (:title (selected db :posts))
                     :page   (:title (selected db :pages))
                     nil)))

^:rct/test
(comment
  (document-title {:site          {:author "Loic"}
                   :view          :detail
                   :selected-slug "x"
                   :posts         [{:slug "x" :title "Post"}]})
  ;=> "Post | Loic"

  (document-title {:site          {:author "Loic"}
                   :view          :page
                   :selected-slug "tldr"
                   :pages         [{:slug "tldr" :title "TLDR"}]})
  ;=> "TLDR | Loic"

  (document-title {:site {:author "Loic"} :view :home}) ;=> "Loic"
  )

(defn select-post
  "Navigate to post detail view, with no heading active yet."
  [db slug]
  (-> db
      (assoc :view :detail :selected-slug slug)
      (dissoc :active-heading)))

^:rct/test
(comment
  (select-post initial-db "my-post")
  ;=>> {:view :detail :selected-slug "my-post"}
  )

(defn go-home
  "Navigate to home view, clearing selection, tag filters and search."
  [db]
  (assoc db :view :home :selected-slug nil :tag-filters #{} :search ""))

^:rct/test
(comment
  (go-home {:view :detail :selected-slug "x" :tag-filters #{"clojure"} :search "magic"})
  ;=>> {:view :home :selected-slug nil :tag-filters #{} :search ""}
  )

(defn go-page
  "Navigate to the page with this slug, or home when no page has that slug.
   The first open of a page sets :page-shown to 0, so a page that streams
   starts at its first word. A later open sets it to nil: the page shows whole."
  [db slug]
  (if (some #(= slug (:slug %)) (:pages db))
    (-> db
        (assoc :view :page :selected-slug slug :tag-filters #{}
               :page-shown (when-not (contains? (:opened-pages db) slug) 0))
        (update :opened-pages conj slug))
    (go-home db)))

^:rct/test
(comment
  (def with-tldr {:pages [{:slug "tldr"}] :view :detail :selected-slug "x"
                  :tag-filters #{"clojure"} :page-shown 9 :opened-pages #{}})

  (go-page with-tldr "tldr")
  ;=>> {:view :page :selected-slug "tldr" :tag-filters #{} :page-shown 0}

  (:opened-pages (go-page with-tldr "tldr")) ;=> #{"tldr"}

  (:page-shown (go-page (assoc with-tldr :opened-pages #{"tldr"}) "tldr")) ;=> nil

  (go-page with-tldr "nope")
  ;=>> {:view :home :selected-slug nil}
  )

(defn- stream-tokens
  "Words of a markdown text, each with the whitespace before it. A heading or
   list marker stays with the word after it."
  [md-content]
  (re-seq #"\s*(?:#+ |[-*] )?\S+" md-content))

^:rct/test
(comment
  (stream-tokens "## Who\n\nI am.\n- **A** b")
  ;=> ["## Who" "\n\nI" " am." "\n- **A**" " b"]
  )

(defn page-revealed
  "The part of the open page shown so far, and whether more words are coming.
   A page a model wrote, with :generated-by, streams in word by word while
   :page-shown counts its words. Any other page shows whole."
  [db]
  (let [{:keys [md-content generated-by]} (selected db :pages)
        shown (:page-shown db)]
    (if (and generated-by shown)
      (let [tokens (stream-tokens md-content)]
        {:md-content (apply str (take shown tokens))
         :streaming? (< shown (count tokens))})
      {:md-content md-content
       :streaming? false})))

^:rct/test
(comment
  (def generated-page {:selected-slug "p"
                       :pages         [{:slug "p" :generated-by "M" :md-content "One two three."}]
                       :page-shown    2})

  (page-revealed generated-page)
  ;=> {:md-content "One two" :streaming? true}

  (page-revealed (update-in generated-page [:pages 0] dissoc :generated-by))
  ;=> {:md-content "One two three." :streaming? false}

  (page-revealed (assoc generated-page :page-shown nil))
  ;=> {:md-content "One two three." :streaming? false}
  )

(defn reveal-page
  "Show one more word of the open page. Return db itself once every word
   shows or another view is open."
  [db]
  (if (and (= :page (:view db)) (:streaming? (page-revealed db)))
    (update db :page-shown inc)
    db))

^:rct/test
(comment
  (def half-shown {:view          :page
                   :selected-slug "p"
                   :pages         [{:slug "p" :generated-by "M" :md-content "One two."}]
                   :page-shown    1})

  (:page-shown (reveal-page half-shown)) ;=> 2

  (def fully-shown (assoc half-shown :page-shown 2))
  (identical? fully-shown (reveal-page fully-shown)) ;=> true

  (def page-left (assoc half-shown :view :home))
  (identical? page-left (reveal-page page-left)) ;=> true
  )

(defn filter-by-tag
  "Navigate to home with a single fresh tag filter."
  [db tag]
  (assoc db :tag-filters #{tag} :view :home :selected-slug nil))

^:rct/test
(comment
  (filter-by-tag {:view :detail :selected-slug "x" :tag-filters #{"web"}} "clojure")
  ;=>> {:tag-filters #{"clojure"} :view :home :selected-slug nil}
  )

(defn toggle-tag
  "Toggle a tag in the filter set. Topics combine with AND logic. A project
   replaces the active project, if any."
  [db tag]
  (let [current      (:tag-filters db #{})
        next-filters (cond
                       (contains? current tag) (disj current tag)
                       (project-tag? db tag)   (into #{tag} (remove #(project-tag? db %)) current)
                       :else                   (conj current tag))]
    (assoc db :tag-filters next-filters :view :home :selected-slug nil)))

^:rct/test
(comment
  (:tag-filters (toggle-tag {:tag-filters #{}} "clojure"))
  ;=> #{"clojure"}

  (:tag-filters (toggle-tag {:tag-filters #{"clojure"}} "web"))
  ;=> #{"clojure" "web"}

  (:tag-filters (toggle-tag {:tag-filters #{"clojure" "web"}} "clojure"))
  ;=> #{"web"}

  (:tag-filters (toggle-tag {:projects    [{:tag "magic"} {:tag "hibou"}]
                             :tag-filters #{"magic" "clojure"}}
                            "hibou"))
  ;=> #{"hibou" "clojure"}
  )

(defn clear-filters
  "Clear tag filters for the given set of tags, keeping others."
  [db tags-to-clear]
  (update db :tag-filters #(reduce disj (or % #{}) tags-to-clear)))

^:rct/test
(comment
  (:tag-filters (clear-filters {:tag-filters #{"hibou" "clojure" "web"}}
                               #{"hibou"}))
  ;=> #{"clojure" "web"}

  (:tag-filters (clear-filters {:tag-filters #{"hibou" "clojure"}}
                               #{"clojure" "web"}))
  ;=> #{"hibou"}

  (:tag-filters (clear-filters {:tag-filters #{}} #{"a"}))
  ;=> #{}
  )
