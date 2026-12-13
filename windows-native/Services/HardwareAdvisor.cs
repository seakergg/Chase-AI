using System.Runtime.InteropServices;

namespace Chase.Windows.Services;

public sealed record HardwareRecommendation(
    string HardwareSummary,
    string Model,
    string EngineStrength,
    string Explanation);

public static class HardwareAdvisor
{
    public static HardwareRecommendation DetectAndRecommend()
    {
        var memory = new MemoryStatusEx { Length = (uint)Marshal.SizeOf<MemoryStatusEx>() };
        var hasMemory = GlobalMemoryStatusEx(ref memory);
        var totalRamGb = hasMemory
            ? Math.Max(1, (int)Math.Round(memory.TotalPhysical / 1024d / 1024d / 1024d))
            : 0;
        var availableRamGb = hasMemory
            ? Math.Max(0, (int)Math.Round(memory.AvailPhys / 1024d / 1024d / 1024d))
            : 0;
        var cores = Environment.ProcessorCount;
        var architecture = RuntimeInformation.OSArchitecture.ToString();

        string model;
        string strength;
        string explanation;
        if (!hasMemory)
        {
            model = "qwen3:4b";
            strength = "balanced";
            explanation = "A fizikai memória adata nem olvasható; óvatos, közepes méretű modellajánlás.";
        }
        else if (totalRamGb < 8 || (totalRamGb < 12 && cores <= 4))
        {
            model = "qwen2.5:1.5b";
            strength = "balanced";
            explanation = "Kevés rendszermemória vagy alacsony magszám mellett kisebb modell ajánlott.";
        }
        else if (totalRamGb < 16)
        {
            model = "qwen3:4b";
            strength = "balanced";
            explanation = "Középkategóriás memória: a 4B modell ésszerű kiindulópont.";
        }
        else if (totalRamGb < 32)
        {
            model = "qwen3:8b";
            strength = "strong";
            explanation = "Legalább 16 GB RAM mellett a 8B modell jó általános fejlesztői kiindulópont.";
        }
        else
        {
            model = "qwen3:14b";
            strength = "maximum";
            explanation = "A memória alapján nagyobb, 14B modell is kipróbálható; a sebesség a GPU-tól és a kvantálástól függ.";
        }

        if (cores <= 4 && totalRamGb >= 16)
            explanation += " A processzormagok száma alacsony, ezért CPU-only futtatás lassú lehet.";

        var summary = hasMemory
            ? $"RAM: {totalRamGb} GB összesen, {availableRamGb} GB jelenleg szabad · CPU: {cores} logikai mag · architektúra: {architecture}"
            : $"RAM: nem sikerült lekérdezni · CPU: {cores} logikai mag · architektúra: {architecture}";

        explanation += " Ez becslés: a dedikált GPU/VRAM és a modell kvantálása nem minden gépen kérdezhető le megbízhatóan. Az ajánlott modell nem feltétlenül van telepítve Ollamába.";
        return new HardwareRecommendation(summary, model, strength, explanation);
    }

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Auto)]
    private struct MemoryStatusEx
    {
        public uint Length;
        public uint MemoryLoad;
        public ulong TotalPhysical;
        public ulong AvailPhys;
        public ulong TotalPageFile;
        public ulong AvailPageFile;
        public ulong TotalVirtual;
        public ulong AvailVirtual;
        public ulong AvailExtendedVirtual;
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Auto, SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GlobalMemoryStatusEx(ref MemoryStatusEx buffer);
}
