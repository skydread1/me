(ns loicb.me.ui.core.views
  "UI components using Replicant defalias.

   Three views: home (profile, tag filter, posts by year), detail (full post)
   and page, such as the TLDR page.
   Components receive {::db state ::dispatch! fn} as namespaced props.
   Markdown content is rendered by loicb.me.ui.core.markdown."
  (:require [replicant.alias :refer [defalias]]
            [loicb.me.ui.core.db :as db]
            [loicb.me.ui.core.markdown :as markdown]))

;;=============================================================================
;; Components
;;=============================================================================

(defn- github-icon
  "GitHub mark as inline SVG, sized in px."
  [size]
  [:svg {:viewBox "0 0 24 24" :width size :height size :fill "currentColor"}
   [:path {:d "M12 0C5.37 0 0 5.37 0 12c0 5.31 3.435 9.795 8.205 11.385.6.105.825-.255.825-.57 0-.285-.015-1.23-.015-2.235-3.015.555-3.795-.735-4.035-1.41-.135-.345-.72-1.41-1.23-1.695-.42-.225-1.02-.78-.015-.795.945-.015 1.62.87 1.845 1.23 1.08 1.815 2.805 1.305 3.495.99.105-.78.42-1.305.765-1.605-2.67-.3-5.46-1.335-5.46-5.925 0-1.305.465-2.385 1.23-3.225-.12-.3-.54-1.53.12-3.18 0 0 1.005-.315 3.3 1.23.96-.27 1.98-.405 3-.405s2.04.135 3 .405c2.295-1.56 3.3-1.23 3.3-1.23.66 1.65.24 2.88.12 3.18.765.84 1.23 1.905 1.23 3.225 0 4.605-2.805 5.625-5.475 5.925.435.375.81 1.095.81 2.22 0 1.605-.015 2.895-.015 3.3 0 .315.225.69.825.57A12.02 12.02 0 0024 12c0-6.63-5.37-12-12-12z"}]])

(defn- repo-links
  "GitHub links for [name url] pairs."
  [repos]
  (for [[repo-name repo-url] repos]
    [:a.repo-link {:href repo-url :target "_blank" :replicant/key repo-name}
     (github-icon 14)
     repo-name]))

(defn- articles-label
  "Article count with the right plural."
  [n]
  (str n (if (= 1 n) " article" " articles")))

^:rct/test
(comment
  (articles-label 1) ;=> "1 article"
  (articles-label 3) ;=> "3 articles"
  )

(defalias site-header
  "Site header with name, links, and theme toggle."
  [{::keys [db dispatch!]}]
  (let [{:keys [author github linkedin]} (:site db)]
    [:header.site-header
     [:div.header-inner
      [:span.site-name
       {:on {:click #(dispatch! {:db db/go-home :history :push})}}
       [:img.site-logo {:src "/logo.png" :alt ""}]
       [:span.site-name-text author]]
      [:div.header-right
       (for [{:keys [slug title nav]} (:pages db)]
         [:a.nav-link
          {:replicant/key slug
           :on            {:click #(dispatch! {:db      (fn [d] (db/go-page d slug))
                                               :history :push
                                               :animate db/reveal-page})}}
          (or nav title)])
       [:a.icon-link
        {:href github :target "_blank" :title "GitHub"}
        (github-icon 20)]
       [:a.icon-link
        {:href linkedin :target "_blank" :title "LinkedIn"}
        [:svg {:viewBox "0 0 24 24" :width "20" :height "20" :fill "currentColor"}
         [:path {:d "M20.447 20.452h-3.554v-5.569c0-1.328-.027-3.037-1.852-3.037-1.853 0-2.136 1.445-2.136 2.939v5.667H9.351V9h3.414v1.561h.046c.477-.9 1.637-1.85 3.37-1.85 3.601 0 4.267 2.37 4.267 5.455v6.286zM5.337 7.433a2.062 2.062 0 01-2.063-2.065 2.064 2.064 0 112.063 2.065zm1.782 13.019H3.555V9h3.564v11.452zM22.225 0H1.771C.792 0 0 .774 0 1.729v20.542C0 23.227.792 24 1.771 24h20.451C23.2 24 24 23.227 24 22.271V1.729C24 .774 23.2 0 22.222 0h.003z"}]]]
       [:button.icon-link
        {:title "Copy email address"
         :on {:click #(let [address (apply str (interpose "@" (get-in db [:site :email])))]
                        (dispatch! {:copy {:text address
                                           :then {:toast "Email address copied"}
                                           :else {:navigate (str "mailto:" address)}}}))}}
        [:svg {:viewBox "0 0 24 24" :width "20" :height "20" :fill "none" :stroke "currentColor" :stroke-width "2" :stroke-linecap "round" :stroke-linejoin "round"}
         [:rect {:x "2" :y "4" :width "20" :height "16" :rx "2"}]
         [:path {:d "M22 7l-10 6L2 7"}]]]
       [:a.icon-link.rss-link
        {:href "/blog/rss/all-feed.xml" :target "_blank" :title "RSS Feed"}
        [:svg {:viewBox "0 0 24 24" :width "20" :height "20" :fill "currentColor"}
         [:circle {:cx "6.18" :cy "17.82" :r "2.18"}]
         [:path {:d "M4 4.44v2.83c7.03 0 12.73 5.7 12.73 12.73h2.83c0-8.59-6.97-15.56-15.56-15.56zm0 5.66v2.83c3.9 0 7.07 3.17 7.07 7.07h2.83c0-5.47-4.43-9.9-9.9-9.9z"}]]]
       [:button.theme-toggle
        {:title "Toggle theme"
         :on {:click #(dispatch! {:theme :toggle})}}
        [:span.show-light
         [:svg {:viewBox "0 0 24 24" :width "18" :height "18" :fill "none" :stroke "currentColor" :stroke-width "2" :stroke-linecap "round" :stroke-linejoin "round"}
          [:path {:d "M21 12.79A9 9 0 1111.21 3 7 7 0 0021 12.79z"}]]]
        [:span.show-dark
         [:svg {:viewBox "0 0 24 24" :width "18" :height "18" :fill "none" :stroke "currentColor" :stroke-width "2" :stroke-linecap "round" :stroke-linejoin "round"}
          [:circle {:cx "12" :cy "12" :r "5"}]
          [:line {:x1 "12" :y1 "1" :x2 "12" :y2 "3"}]
          [:line {:x1 "12" :y1 "21" :x2 "12" :y2 "23"}]
          [:line {:x1 "4.22" :y1 "4.22" :x2 "5.64" :y2 "5.64"}]
          [:line {:x1 "18.36" :y1 "18.36" :x2 "19.78" :y2 "19.78"}]
          [:line {:x1 "1" :y1 "12" :x2 "3" :y2 "12"}]
          [:line {:x1 "21" :y1 "12" :x2 "23" :y2 "12"}]
          [:line {:x1 "4.22" :y1 "19.78" :x2 "5.64" :y2 "18.36"}]
          [:line {:x1 "18.36" :y1 "5.64" :x2 "19.78" :y2 "4.22"}]]]]]]]))

(defn tag-classes
  "Build CSS class vector for a tag button/badge."
  [db tag active-tags]
  (cond-> []
    (contains? active-tags tag) (conj "active")
    (db/project-tag? db tag)    (conj "project")))

(defn- tag-btn
  "Tag filter button with toggle semantics."
  [db dispatch! tag label]
  [:button.tag-btn
   {:replicant/key tag
    :class         (tag-classes db tag (:tag-filters db #{}))
    :on            {:click #(dispatch! {:db      (fn [d] (db/toggle-tag d tag))
                                        :history :push})}}
   label])

(defn tag-bar
  "Tag filter bar. Two rows: projects and topics, each with scoped All button.
   Topics past the most used ones sit behind the More/Less button."
  [{::keys [db dispatch!]}]
  (let [projects            (:projects db)
        {:keys [main more]} (db/topic-groups db)
        active-tags         (:tag-filters db #{})
        ptag-set            (set (map :tag projects))
        ttag-set            (set (concat main more))]
    (when (or (seq projects) (seq main))
      [:div.tag-bar-container
       (when (seq projects)
         [:div.tag-row
          [:span.tag-label "Projects"]
          [:div.tag-group
           [:button.tag-btn.project
            {:class (when-not (some ptag-set active-tags) "active")
             :on {:click #(dispatch! {:db (fn [d] (db/clear-filters d ptag-set))
                                      :history :push})}}
            "All"]
           (for [{:keys [tag name]} projects]
             (tag-btn db dispatch! tag name))]])
       (when (seq main)
         [:div.tag-row
          [:span.tag-label "Topics"]
          [:div.tag-group
           [:button.tag-btn
            {:class (when-not (some ttag-set active-tags) "active")
             :on {:click #(dispatch! {:db (fn [d] (db/clear-filters d ttag-set))
                                      :history :push})}}
            "All"]
           (for [tag main]
             (tag-btn db dispatch! tag tag))
           (when (seq more)
             [:button.tag-btn.tag-more
              {:on {:click #(dispatch! {:db db/toggle-topics})}}
              (if (:show-all-topics? db)
                "Less"
                (str "More (" (count more) ")"))])
           (when (:show-all-topics? db)
             (for [tag more]
               (tag-btn db dispatch! tag tag)))]])])))

(defn post-card
  "Single post item in the list."
  [{::keys [db dispatch!]} post]
  (let [{:keys [slug title date tags md-content-short reading-minutes]} post
        active-tags (:tag-filters db #{})]
    [:li.post-item {:replicant/key slug}
     [:div.post-title
      [:a {:on {:click #(dispatch! {:db      (fn [d] (db/select-post d slug))
                                    :history :push})}}
       title]]
     [:div.post-meta
      [:span.post-date date]
      [:span.post-date (str reading-minutes " min read")]
      (when (seq tags)
        [:span.post-tags
         (for [tag tags]
           [:span.post-tag {:replicant/key tag
                            :class         (tag-classes db tag active-tags)
                            :on {:click #(dispatch! {:db      (fn [d] (db/toggle-tag d tag))
                                                     :history :push})}}
            tag])])]
     (when (seq md-content-short)
       [:div.post-tldr (markdown/render-markdown md-content-short dispatch!)])]))

(defn project-card
  "Description of a project, shown above its filtered articles."
  [{:keys [tag name md-content repos]} dispatch!]
  [:div.project-card {:replicant/key tag}
   [:h2.project-card-name name]
   [:div.project-summary (markdown/render-markdown md-content dispatch!)]
   [:div.post-repos
    [:span (if (seq repos) "Open source: " "Closed source")]
    (repo-links repos)]])

(defalias post-list-view
  "Home page: profile, search, tag filter, the selected project's card and the
   posts grouped by year."
  [{::keys [db dispatch!] :as props}]
  (let [{:keys [author title company company-url location bio years-experience highlights]} (:site db)
        total    (count (db/listed-posts db))
        filtered (count (db/filtered-posts db))]
    [:div
     [:div.profile-section
      [:h1.profile-name author]
      [:p.subtitle title " at " [:a {:href company-url :target "_blank"} company] " · " location]
      [:p.profile-highlights
       [:span.highlight-neutral (str years-experience " yrs experience")]
       (for [{:keys [label tag]} highlights]
         [:a {:replicant/key label
              :class         (if (db/project-tag? db tag) "highlight-project" "highlight-topic")
              :on            {:click #(dispatch! {:db      (fn [d] (db/filter-by-tag d tag))
                                                  :history :push})}}
          label])]
      [:p.bio bio]]
     [:div.articles-heading
      [:h2.section-title "Articles"]
      [:span.article-count
       (if (= filtered total)
         (articles-label total)
         (str filtered " of " (articles-label total)))]]
     [:input.search-input
      {:type        "search"
       :placeholder "Search articles"
       :aria-label  "Search articles"
       :value       (:search db)
       :on          {:input (fn [e] (dispatch! {:db #(db/set-search % (.. e -target -value))}))}}]
     (tag-bar props)
     (some-> (db/active-project db) (project-card dispatch!))
     (when (zero? filtered)
       [:p.no-results "No articles match."])
     (for [{:keys [year posts open?]} (db/year-groups db)]
       [:details.year-group {:replicant/key year :open open?}
        [:summary.year-heading
         year
         [:span.year-count (articles-label (count posts))]]
        [:ul.post-list
         (for [post posts]
           (post-card props post))]])]))

(defn- toc-list
  "Links to the headings, the one to active-id marked as the current one."
  [headings active-id]
  [:ul.toc-list
   (for [{:keys [level text id]} headings]
     [:li {:replicant/key id
           :class         (when (= level 3) "toc-h3")}
      [:a {:href         (str "#" id)
           :aria-current (when (= id active-id) "location")}
       text]])])

(defn toc
  "Table of contents rendered from extracted headings, collapsed above the
   article and in a sidebar. Only shown when there are 2+ headings."
  [headings active-id]
  (when (> (count headings) 1)
    [:nav.toc
     [:details.toc-collapsible
      [:summary "Contents"]
      (toc-list headings active-id)]
     [:div.toc-sidebar
      [:p.toc-title "Contents"]
      (toc-list headings active-id)]]))

^:rct/test
(comment
  (def two-headings [{:level 2 :text "Intro" :id "intro"}
                     {:level 3 :text "Detail" :id "detail"}])
  (toc (take 1 two-headings) nil) ;=> nil
  (first (toc two-headings nil)) ;=> :nav.toc
  (->> (toc-list two-headings "detail")
       (tree-seq sequential? seq)
       (keep #(when (and (map? %) (:aria-current %)) (:href %))))
  ;=> ["#detail"]
  )

(defalias post-detail-view
  "Post detail: back link + title + meta + TOC + rendered markdown content."
  [{::keys [db dispatch!]}]
  (when-let [post (db/selected db :posts)]
    (let [{:keys [title date tags repos md-content slug reading-minutes]} post
          headings (db/extract-headings md-content)]
      [:article.post-detail
       [:a.back-link {:on {:click #(dispatch! {:db db/go-home
                                               :history :push})}}
        "<- Back"]
       [:h1 title]
       [:div.post-meta
        [:span.post-date date]
        [:span.post-date (str reading-minutes " min read")]
        (when (seq tags)
          [:span.post-tags
           (for [tag tags]
             [:span.post-tag {:replicant/key tag
                              :class (when (db/project-tag? db tag) "project")
                              :on {:click #(dispatch! {:db      (fn [d] (db/filter-by-tag d tag))
                                                       :history :push})}}
              tag])])]
       (when (seq repos)
         [:div.post-repos
          [:span "Repos: "]
          (repo-links repos)])
       (toc headings (:active-heading db))
       [:div.markdown-content {:replicant/key slug}
        (markdown/render-markdown md-content dispatch!)]
       (when (> (count headings) 1)
         [:div.back-to-top
          [:a {:href "#"} "Back to top"]])])))

(defalias page-view
  "Page: back link, title and, for a page a model wrote, its credit line.
   Then the markdown, revealed word by word with a cursor while it streams.
   A :layout in the frontmatter, such as cards, becomes a layout- class."
  [{::keys [db dispatch!]}]
  (let [{:keys [slug title layout generated-by generated-from date]} (db/selected db :pages)
        {:keys [md-content streaming?]} (db/page-revealed db)]
    [:article.post-detail {:class (some->> layout (str "layout-"))}
     [:a.back-link {:on {:click #(dispatch! {:db db/go-home
                                             :history :push})}}
      "<- Back"]
     [:h1 title]
     (when generated-by
       [:p.generated-note
        (str "Generated by " generated-by " on " date
             (when generated-from (str " from " generated-from)))])
     [:div.markdown-content {:replicant/key slug
                             :class         (when streaming? "streaming")}
      (markdown/render-markdown md-content dispatch!)]]))

(defn app-view
  "Root view. Switches between home, detail and page based on :view in db."
  [{::keys [db _dispatch!] :as props}]
  [:div.app-container
   [::site-header props]
   [:main.main-content
    (case (:view db)
      :detail [::post-detail-view props]
      :page   [::page-view props]
      [::post-list-view props])]
   [:footer.site-footer
    [:span (:footer (:site db))]
    [:span.version (str "v" (:version db))]]
   (when-let [message (:toast db)]
     [:div.toast {:role "status"} message])])
