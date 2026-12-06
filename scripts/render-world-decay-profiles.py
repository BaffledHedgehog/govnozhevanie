"""Plot measured native terrain columns; never loads or changes Minecraft worlds."""
import json
from pathlib import Path
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.colors import ListedColormap
import numpy as np

ROOT=Path(__file__).resolve().parents[1]
source=ROOT/".tools/ronin-check/world-decay-profiles.json"
data=json.loads(source.read_text(encoding="utf-8"))
palette=ListedColormap(["#f0f3f6","#43515d","#318bd6","#e56b22"])
lookup={".":0,"S":1,"W":2,"L":3}
fig,axes=plt.subplots(2,4,figsize=(14,7),layout="constrained")
for ax,profile in zip(axes.flat,data["profiles"]):
    values=np.array([[lookup[cell] for cell in row] for row in profile["columns"]],dtype=np.uint8).T
    ax.imshow(values,origin="lower",aspect="auto",interpolation="nearest",cmap=palette,vmin=0,vmax=3,
              extent=(0,values.shape[1],data["minY"],data["maxY"]))
    ax.axhline(256,color="#d03948",lw=.6,ls="--")
    ax.set(title=f"Distance {profile['distance']:,}",xlabel="Sample column",ylabel="Y")
axes.flat[-1].axis("off")
axes.flat[-1].text(.05,.9,"Native getBaseColumn\n256 columns per distance\n16 x 16 sites, 64-block spacing\n\nWhite: air\nGray: solid terrain\nBlue: water\nOrange: lava\nDashed: Y=256",va="top",fontsize=11)
fig.suptitle("Distance noise changes terrain throughout the build height")
fig.savefig(ROOT/"validation/world-decay-profiles.png",dpi=100)
plt.close(fig)
summary={key:value for key,value in data.items() if key!="profiles"}
summary["profiles"]=[{key:value for key,value in profile.items() if key!="columns"} for profile in data["profiles"]]
(ROOT/"validation/world-decay-height-bands.json").write_text(json.dumps(summary,indent=2)+"\n",encoding="utf-8")
