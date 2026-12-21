"""Run with python studio.py or python studio.py EXPORT_DIR --build"""
from pathlib import Path
import argparse
import sys
import os
from scene import Project
from PIL import Image, ImageOps


class Studio:
    def __init__(self, window, project):
        import tkinter as tk
        from tkinter import ttk
        from PIL import ImageTk
        self.tk, self.image_tk = tk, ImageTk
        self.root, self.project = window, project
        self.points, self.masks, self.region = [], [], []
        self.photo = self.uid = None
        self.items = list(project.items)
        window.title("沿途   /   实拍立面工作台")
        window.geometry("1140x750")
        window.minsize(860, 600)
        window.configure(bg="#f1f4ef")
        style = ttk.Style()
        style.theme_use("clam")
        style.configure("TButton", background="#deece5", foreground="#10352d", padding=7, borderwidth=0)
        style.configure("Go.TButton", background="#00674f", foreground="white")
        style.map("Go.TButton", background=[("active", "#0c8064")])
        rail = tk.Frame(window, bg="#f1f4ef", padx=16, pady=12, width=310)
        rail.pack(side="left", fill="y")
        def label(text, large=False):
            lab = tk.Label(rail, text=text, anchor="w", justify="left", wraplength=278,
                           fg="#0c3830", bg="#f1f4ef", font=("Microsoft YaHei UI", 14 if large else 10, "bold" if large else "normal"))
            lab.pack(fill="x", pady=4)
            return lab
        label("沿途   /   立面工作台", True)
        label(f"{len(project.faces)} 个立面    {len(self.items)} 张已确认图")
        self.select = tk.Listbox(rail, width=32, height=6, selectbackground="#00674f", activestyle="none",
                                 font=("Microsoft YaHei UI", 10), bd=0, highlightthickness=0)
        self.select.pack(fill="both", expand=True, pady=3)
        for i, uid in enumerate(self.items):
            f = project.items[uid][0]
            self.select.insert("end", f"{i+1:02}  {f.get('face') or f.get('prototype') or f['kind']} · {f['take_ms']/1000:.1f} s")
        self.select.bind("<<ListboxSelect>>", self.load)
        label("依次点左上、右上、右下、左下。立面要框完整，路面框一块可重复区域。")
        bar = tk.Frame(rail, bg="#f1f4ef")
        bar.pack(fill="x")
        self.privacy = tk.BooleanVar()
        tk.Checkbutton(bar, variable=self.privacy, text="两点打码", bg="#f1f4ef").pack(side="left")
        ttk.Button(bar, text="清空选点", command=self.clear).pack(side="right")
        label("路面宽、长（米），用空格分隔")
        self.size = tk.Entry(rail)
        self.size.insert(0, "1 1")
        self.size.pack(fill="x", ipady=3)
        label("可选入口体块，输入中心横向比例、宽、高、凸出米数，例如 0.5 2 3 0.4")
        self.door = tk.Entry(rail)
        self.door.pack(fill="x", ipady=3)
        for name, command in [("校正并绑定实拍图", self.bind), ("关联已修订贴图", self.edit),
                              ("移除当前表面绑定", self.unbind), ("装配并保存新版本", self.build)]:
            ttk.Button(rail, text=name, command=lambda cb=command:self.safe(cb),
                       style="Go.TButton" if command in [self.build, self.bind] else "TButton").pack(fill="x", pady=3)
        self.status = label("原片只读。没有确认图时可装配地图底座。")
        self.canvas = tk.Canvas(window, bg="#102b28", highlightthickness=0, cursor="crosshair")
        self.canvas.pack(side="right", fill="both", expand=True)
        self.canvas.bind("<Configure>", lambda e:self.draw())
        self.canvas.bind("<Button-1>", self.click)
        if self.items:
            self.select.selection_set(0)
            self.load()

    def safe(self, cb):
        from tkinter import messagebox
        try:
            cb()
        except Exception as exc:
            messagebox.showerror("未执行", str(exc))

    def load(self, event=None):
        if not self.select.curselection():
            return
        self.uid = self.items[self.select.curselection()[0]]
        f, path = self.project.items[self.uid]
        self.key = f.get("face") or f["kind"]
        with Image.open(path) as im:
            self.photo = ImageOps.exif_transpose(im).convert("RGB")
        self.clear()
        last = self.project.tiles.get(self.key, {})
        self.door.delete(0, "end")
        if last.get("id") == self.uid:
            self.points = list(last["corners"])
            self.masks = list(last["masks"])
            if last.get("door"):
                self.door.insert(0, " ".join(map(str, last["door"])))
            if self.key == "paving":
                self.size.delete(0, "end")
                self.size.insert(0, " ".join(map(str, last["metres"])))
        self.status.config(text=self.key+"   ·   "+("已绑定实拍" if last else "待处理"))
        self.draw()

    def clear(self):
        self.points, self.masks, self.region = [], [], []
        self.draw()

    def draw(self):
        c = self.canvas
        c.delete("all")
        w, h = c.winfo_width(), c.winfo_height()
        if self.photo is None:
            c.create_text(w/2, h/2, text="手机确认参考图后再导出，可在这里进行四角校正", fill="white")
            return
        if min(w, h) < 45:
            return
        im = ImageOps.contain(self.photo, (w-32, h-32), method=Image.Resampling.BILINEAR)
        self.tkpic = self.image_tk.PhotoImage(im)
        self.x, self.y, self.w, self.h = (w-im.width)//2, (h-im.height)//2, im.width, im.height
        c.create_image(self.x, self.y, image=self.tkpic, anchor="nw")
        def pos(pt):
            return self.x+pt[0]*self.w, self.y+pt[1]*self.h
        for a, b in self.masks:
            c.create_rectangle(*pos(a), *pos(b), fill="#4e5453", outline="#ffc566")
        for i, a in enumerate(self.points):
            if i or len(self.points)==4:
                c.create_line(*pos(self.points[i-1]), *pos(a), fill="#baf58e", width=2)
            x, y = pos(a)
            c.create_oval(x-10, y-10, x+10, y+10, fill="#baf58e", outline="#102b28")
            c.create_text(x, y, text=str(i+1))
        if self.region:
            x, y = pos(self.region[0])
            c.create_oval(x-6, y-6, x+6, y+6, fill="#ffc566")

    def click(self, event):
        if not self.photo or not hasattr(self, "x"):
            return
        p = ((event.x-self.x)/self.w, (event.y-self.y)/self.h)
        if not all(0<=n<=1 for n in p):
            return
        if self.privacy.get():
            self.region.append(p)
            if len(self.region)==2:
                self.masks.append(self.region)
                self.region=[]
        elif len(self.points)<4:
            self.points.append(p)
        self.draw()

    def require(self):
        if not self.uid:
            raise ValueError("此导出没有已确认的原片 JPG，请在手机图库确认并勾选参考图导出")

    def bind(self):
        from tkinter import messagebox
        self.require()
        if self.region:
            raise ValueError("请完成打码矩形")
        if self.key in self.project.tiles and not messagebox.askyesno("替换本面", "将更新当前绑定。已装配的历史版本保留，继续吗？"):
            return
        params = list(map(float, self.door.get().split())) or None
        if params and (len(params)!=4 or self.key=="paving"):
            raise ValueError("入口仅用于立面，需填写四个数")
        path = self.project.texture(self.uid, self.points, list(map(float,self.size.get().split())), self.masks, params)
        self.status.config(text="已生成实拍基本色贴图，双击纹理文件可供本地编辑")
        self.preview(path)

    def preview(self, file):
        popup = self.tk.Toplevel(self.root)
        popup.title("透视校正预览")
        with Image.open(file) as im:
            view = self.image_tk.PhotoImage(ImageOps.contain(im, (700, 470)))
        lab = self.tk.Label(popup, image=view)
        lab.image = view
        lab.pack()
        box = self.tk.Entry(popup, width=84)
        box.insert(0, str(file))
        box.pack(fill="x")

    def edit(self):
        from tkinter import filedialog, messagebox
        self.require()
        path = filedialog.askopenfilename(title="选择同尺寸修订图", filetypes=[("图片", "*.png *.jpg *.jpeg")])
        if path:
            ai = messagebox.askyesnocancel("记录来源", "这张图是否包含 AI 生成或补全？选择否将标记为人工修订")
            if ai is None:
                return
            self.project.edit(self.uid, path, "ai_assisted" if ai else "manual_edit")
            self.status.config(text="已保留原实拍版本，修订图用于 C 版")

    def unbind(self):
        from tkinter import messagebox
        self.require()
        if self.key in self.project.tiles and messagebox.askyesno("解除绑定", "移除这面的当前贴图，保留缓存与旧版本？"):
            del self.project.tiles[self.key]
            self.project.save()
            self.load()

    def build(self):
        from tkinter import messagebox
        path, stats = self.project.build()
        self.status.config(text=f"版本 {path.name}，变动 {len(stats['changed'])} 项")
        messagebox.showinfo("装配完成", "已生成 GLB 和 audit.json\n"+str(path)+"\n未绑定立面 "+str(len(stats["noPhoto"])))
        if sys.platform == "win32":
            os.startfile(path)


if __name__=="__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("folder", nargs="?")
    parser.add_argument("--workspace")
    parser.add_argument("--build", action="store_true")
    args = parser.parse_args()
    if args.build:
        if not args.folder:
            parser.error("请提供导出根目录")
        if any(Path(args.folder).glob("roads/*/space_report.json")):
            from space_glb import rooms
            print(rooms(args.folder, args.workspace))
        else:
            print(Project(args.folder, args.workspace).build()[0])
    else:
        import tkinter as tk
        from tkinter import filedialog, messagebox
        window = tk.Tk()
        window.withdraw()
        folder = args.folder or filedialog.askdirectory(title="选择手机导出根目录")
        if folder:
            try:
                if any(Path(folder).glob("roads/*/space_report.json")):
                    from space_glb import rooms
                    if not messagebox.askyesno("自由空间", "使用相机照片和深度网格生成 GLB？每个独立坐标系分开保存。模型和嵌入照片可能涉及个人隐私。"):
                        sys.exit(0)
                    window.title("沿途 · 自由空间")
                    tk.Label(window,text="正在核对深度与相机照片，请稍候…",padx=30,pady=25).pack()
                    window.deiconify()
                    window.update()
                    dest = rooms(folder, args.workspace)
                    messagebox.showinfo("装配完成", "结果已保存至 "+str(dest))
                    if sys.platform == "win32":
                        os.startfile(dest)
                    sys.exit(0)
                studio = Studio(window, Project(folder, args.workspace))
                window.deiconify()
                window.mainloop()
            except Exception as exc:
                messagebox.showerror("无法打开项目", str(exc))
                raise
