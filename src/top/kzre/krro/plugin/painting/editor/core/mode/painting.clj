(ns top.kzre.krro.plugin.painting.editor.core.mode.painting
  "单张画布的绘制, 插画，漫画走这个流程。绘制数据直接进入 CanvasData."
  (:require
   [taoensso.timbre :as log]
   [top.kzre.krro.core.core :as kcc]
   [top.kzre.krro.core.frame :as frame]
   [top.kzre.krro.plugin.painting.core.spec :as spec]
   [top.kzre.krro.plugin.painting.core.store :as store]
   [top.kzre.krro.plugin.painting.editor.core.ui.layer-browser :as lb]
   [top.kzre.krro.plugin.painting.editor.core.ui.tool-bar :as tb]
   [top.kzre.krro.ui.core.core :as krro.ui])
  (:import
    (top.kzre.krro.ui.core.spec IElement)
    [top.kzre.krro.util.math KMath]))

(def ^:private divider-width 5)

;; TODO 场外通信
(def ^:private toggle-tool-bar-key ::toggle-tool-bar)

(defn ensure-canvas [state-atom canvas-id]
  (let [[old _] (swap-vals! state-atom assoc :canvas-id canvas-id)]
    (if-let [old-canvas-id (:canvas-id old)]
      (when-not (= old-canvas-id canvas-id)
        ;; 切换资源
        (store/unreg-canvas-store canvas-id)
        (when canvas-id
          (store/reg-canvas-store canvas-id)))
      ;; 创建资源
      (when canvas-id
        (store/reg-canvas-store canvas-id)))))

;; TODO FIX menu 使用注册的方式编写，因为各个插件共用一个menu
(defn- canvas-container-key [] ::canvas-container)

;(menu-bar/menu-bar frame)
(defn- component [_]
  (log/info "create component instance")
  (let [state-atom  (atom {})
        split-atom 
        (atom 
          {:dragging false
           :start-x nil
           :start-left-basis 200
           :left-basis 200})
        canvas-container-atom (atom nil)
        ]
    {:on-unmount
     (fn [_]
       ;; 画布资源，由SPA 组件管理
       (ensure-canvas state-atom nil))
     :on-mount
     (fn [_ frame]
       (let [canvas-container-ref (krro.ui/ref frame (canvas-container-key))
             dom-ref (krro.ui/ref frame ::dom)]
         (log/info "find canvas container ref=" canvas-container-ref)
         (log/info "find dom ref=" dom-ref)
         (reset! canvas-container-atom canvas-container-ref)))
     :render
     (fn [_ frame]
       ;; 每个Frame 只可能出现单个 Canvas
       (let [canvas-id (frame/param frame spec/canvas-id-key)]
         (ensure-canvas state-atom canvas-id)
         (if canvas-id
           [:dom {:ref ::dom}
            [:div {:style {:width "100%"
                           :height "100%"}}
             [:div {:style {:display "flex"
                            :flex-direction "column"
                            :width "100%"
                            :height "100%"
                           }
                    }
              ;; 顶部工具选择栏
              (tb/tool-bar-vnode
                {:style {:width "auto"}}
                canvas-id frame)
              [:div {:ref (canvas-container-key)
                     :style
                     {:flex-grow 1

                      :display "flex"
                      :flex-direction "row"}}
               ;; 左侧画布
               [:krro.painting/canvas
                {:krro.painting/canvas-id canvas-id
                 :style
                 {:flex-basis
                  (let [{:keys [left-basis]} @split-atom]
                    (log/info "set flex-basis=" left-basis)
                    (str (double left-basis) "px"))
                  }}]
               [:div
                {:style
                 {:width (str divider-width "px")
                  :cursor "h_resize"}
                 :on-drag
                 (fn [{:keys [screen-x]}]
                  (let [{:keys [dragging start-x start-left-basis]} @split-atom]
                    (when (and dragging start-x start-left-basis)
                      (let [delta (- screen-x start-x)
                           ^IElement canvas-container @canvas-container-atom
                            new-basis (double (+ start-left-basis delta))
                            ]
                        (swap! split-atom assoc
                               :left-basis (KMath/clampD new-basis
                                                         0
                                                         (- (.getWidth canvas-container)
                                                            divider-width)))
                        (kcc/rerender! frame)
                        (log/info "on drag, new-basis=" new-basis))
                      )))
                 :on-press
                 (fn [{:keys [screen-x]}]
                   (swap! split-atom assoc
                          :dragging true
                          :start-x screen-x
                          :start-left-basis (:left-basis @split-atom)))
                 :on-release
                 (fn [e]
                   (swap! split-atom assoc
                          :dragging false))}]
               ;; 右侧图层面板
               (lb/layer-browser
                 {:style
                  {:flex-grow 1
                   }}
                 canvas-id frame)]]]]
           [:text :content "Invalid Canvas State."])
         ))}))


(defn mount
  []
  (krro.ui/reg-component ::component component)
  (kcc/define-major-mode
    :krro.painting/painting
    :layout [::component]
    :keymap
    {:l     :krro.painting/log-layers
     :s     :krro.painting.anchor/enter-adjust-width-modal
     :e     :krro.painting.anchor/enter-extrude-anchor-modal
     :x     :krro.painting/delete-selected-anchors
     [:C-g] :krro.painting/group-selected-layers})
  )