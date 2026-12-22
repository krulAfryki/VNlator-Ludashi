// Unity VideoPlayer probe used in research/top300/04: built as VProbe.dll with mcs against a Unity 2022.3 Mono game's Managed/
// folder and added to its ScriptingAssemblies.json (type 16) and RuntimeInitializeOnLoads.json (VProbeBoot.Start, loadTypes 0).
using System.Collections; using UnityEngine; using UnityEngine.Video;
public static class VProbeBoot {
  public static void Start() { var go = new GameObject("vprobe"); Object.DontDestroyOnLoad(go); go.AddComponent<VProbe>(); }
}
public class VProbe : MonoBehaviour {
  VideoPlayer vp; RenderTexture rt; Texture2D one; float t0, next;
  IEnumerator Start() {
    Debug.Log("VPROBE device=" + SystemInfo.graphicsDeviceType + " vendor=0x" + SystemInfo.graphicsDeviceVendorID.ToString("x"));
    yield return new WaitForSeconds(8f);
    VideoClip[] clips = new VideoClip[0];
    foreach (var ab in AssetBundle.GetAllLoadedAssetBundles()) { if (ab.name.Contains("movie")) clips = ab.LoadAllAssets<VideoClip>(); }
    if (clips.Length == 0) clips = AssetBundle.LoadFromFile(System.IO.Path.Combine(Application.dataPath, "../CatSystem/movie")).LoadAllAssets<VideoClip>();
    Debug.Log("VPROBE clips=" + clips.Length + " " + (clips.Length>0 ? clips[0].name : ""));
    rt = new RenderTexture(1280, 720, 0); one = new Texture2D(1,1,TextureFormat.RGBA32,false);
    vp = gameObject.AddComponent<VideoPlayer>();
    vp.playOnAwake = false; vp.source = VideoSource.VideoClip; vp.clip = clips[0];
    vp.renderMode = VideoRenderMode.RenderTexture; vp.targetTexture = rt; vp.isLooping = true;
    vp.errorReceived += (p, m) => Debug.Log("VPROBE error " + m);
    vp.prepareCompleted += p => { Debug.Log("VPROBE prepared " + p.width + "x" + p.height); p.Play(); };
    vp.Prepare(); t0 = Time.realtimeSinceStartup; yield break;
  }
  void OnGUI() {
    if (rt == null) return;
    GUI.depth = -10000;
    if (vp != null && vp.isPrepared) GUI.DrawTexture(new Rect(0,0,Screen.width,Screen.height), rt, ScaleMode.StretchToFill, false);
    if (Event.current.type == EventType.Repaint && vp != null && Time.realtimeSinceStartup > next) {
      next = Time.realtimeSinceStartup + 3f;
      var old = RenderTexture.active; RenderTexture.active = rt;
      long sum = 0; int nonblack = 0; Color32 mid = new Color32();
      for (int i = 1; i < 8; i++) for (int j = 1; j < 8; j++) {
        one.ReadPixels(new Rect(i*160, j*90, 1, 1), 0, 0); var c = one.GetPixels32()[0];
        sum += c.r + c.g + c.b; if (c.r + c.g + c.b > 30) nonblack++; if (i==4 && j==4) mid = c; }
      RenderTexture.active = old;
      Debug.Log("VPROBE t=" + (Time.realtimeSinceStartup - t0).ToString("0") + " prepared=" + vp.isPrepared + " playing=" + vp.isPlaying + " frame=" + vp.frame + " nonblack=" + nonblack + "/49 sum=" + sum + " mid=" + mid);
    }
  }
}
