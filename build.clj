(ns build
  (:require [loicb.me.build.html :as html]
            [loicb.me.build.rss :as rss]))

(defn rss-feeds
  "Generate all configured RSS feeds."
  [_]
  (rss/generate-all))

(defn pages
  "Write the HTML pages into out-dir."
  [{:keys [out-dir]}]
  (html/write-pages! out-dir))
