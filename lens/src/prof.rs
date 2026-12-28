//! Turns raw samples from the profiler into "which of my own lines took the time".
use std::collections::{HashMap, HashSet};

/// Each output line: samples on the line itself or below it, file, line, function.
/// The first line is `total <n>`, the second `other <n>` for time never traced to the project.
pub fn report(bin: &str, samples: &str, root: &str) -> Result<String, String> {
    let raw = std::fs::read(samples).map_err(|e| e.to_string())?;
    let cut = raw.iter().position(|b| *b == 0).ok_or("no samples")?;
    let maps = String::from_utf8_lossy(&raw[..cut]);
    let real = std::fs::canonicalize(bin).map_err(|e| e.to_string())?;
    let mine = maps.lines().filter(|l| l.ends_with(real.to_str().unwrap_or(bin)));
    let ranges: Vec<(u64, u64)> = mine.filter_map(|l| { let (a, b) = l.split(' ').next()?.split_once('-')?; Some((u64::from_str_radix(a, 16).ok()?, u64::from_str_radix(b, 16).ok()?)) }).collect();
    let base = ranges.iter().map(|r| r.0).min().ok_or("the program was not found in its own memory map")?;
    let end = ranges.iter().map(|r| r.1).max().unwrap();
    let info = addr2line::Loader::new(&real).map_err(|e| e.to_string())?;

    let words: Vec<u64> = raw[cut + 1..].chunks_exact(8).map(|c| u64::from_le_bytes(c.try_into().unwrap())).collect();
    let mut known: HashMap<u64, Vec<(String, u32, String)>> = HashMap::new();
    let mut lines: HashMap<(String, u32, String), (u32, u32)> = HashMap::new();
    let (mut i, mut total, mut other) = (0, 0u32, 0u32);
    while i < words.len() {
        let n = words[i] as usize;
        let Some(stack) = words.get(i + 1..i + 1 + n) else { break };
        i += n + 1; total += 1;
        let mut seen = HashSet::new(); let mut first = true;
        for (k, pc) in stack.iter().enumerate() {
            if *pc < base || *pc >= end { continue }
            // a return address belongs to the call just before it
            let at = pc - base - (k > 0) as u64;
            let here = known.entry(at).or_insert_with(|| {
                let mut v = vec![];
                if let Ok(mut f) = info.find_frames(at) { while let Ok(Some(x)) = f.next() {
                    let name = x.function.as_ref().and_then(|n| n.demangle().ok()).map(|s| s.into_owned()).unwrap_or_default();
                    if let Some(l) = x.location { if let (Some(file), Some(line)) = (l.file, l.line) { v.push((file.to_string(), line, name)); } }
                } }
                v
            });
            for (file, line, name) in here.iter() {
                let short = if let Some(s) = file.strip_prefix(root) { s.trim_start_matches('/') } else if file.starts_with('/') { continue } else { file };
                if !short.starts_with("src/") { continue }
                let key = (short.to_string(), *line, name.clone());
                if seen.insert((key.0.clone(), *line)) { let e = lines.entry(key).or_default(); e.0 += 1; if first { e.1 += 1; first = false } }
            }
        }
        if first { other += 1 }
    }
    let mut v: Vec<_> = lines.into_iter().collect();
    v.sort_by(|a, b| b.1.1.cmp(&a.1.1).then(b.1.0.cmp(&a.1.0)));
    let mut out = format!("total\t{total}\nother\t{other}\n");
    for ((f, l, n), (all, own)) in v.into_iter().take(60) { out += &format!("{own}\t{all}\t{f}\t{l}\t{n}\n"); }
    Ok(out)
}
