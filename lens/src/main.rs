//! Rewrites a Rust source file so that running it leaves a record of its memory.
//!
//! Every insertion stays on the line it was made on, so line numbers in the
//! rewritten file match the file the learner is looking at.
//!
//! usage: lens <in.rs> <out.rs> [--root <runtime.rs>]
mod prof;
use quote::ToTokens;
use syn::{spanned::Spanned, visit::Visit};

struct Inserts {
    at: Vec<(usize, usize, String)>,
    n: usize,
}

impl Inserts {
    fn put(&mut self, pos: usize, text: String) {
        self.n += 1;
        self.at.push((pos, self.n, text));
    }
}

const L: &str = "crate::__lens::";

fn names(p: &syn::Pat, out: &mut Vec<String>) {
    use syn::Pat::*;
    match p {
        Ident(i) => {
            let n = i.ident.to_string();
            if n.starts_with(|c: char| c.is_lowercase() || c == '_') && !n.starts_with("__") {
                out.push(n);
            }
            if let Some((_, sub)) = &i.subpat {
                names(sub, out);
            }
        }
        Type(t) => names(&t.pat, out),
        Tuple(t) => t.elems.iter().for_each(|e| names(e, out)),
        TupleStruct(t) => t.elems.iter().for_each(|e| names(e, out)),
        Struct(s) => s.fields.iter().for_each(|f| names(&f.pat, out)),
        Slice(s) => s.elems.iter().for_each(|e| names(e, out)),
        Reference(r) => names(&r.pat, out),
        Paren(r) => names(&r.pat, out),
        _ => {}
    }
}

fn vars(p: &syn::Pat) -> String {
    let mut v = vec![];
    names(p, &mut v);
    v.iter().map(|n| format!("{L}var(\"{n}\",&raw const {n});")).collect()
}

impl Inserts {
    fn block(&mut self, b: &syn::Block, prelude: String) {
        let open = b.brace_token.span.open().byte_range().end;
        let close = b.brace_token.span.close().start().line;
        self.put(open, format!("let __s={L}scope({close});{prelude}"));
        for s in &b.stmts {
            if matches!(s, syn::Stmt::Item(_)) {
                continue;
            }
            let line = s.span().start().line;
            self.put(s.span().byte_range().start, format!("{L}at({line});"));
            if let syn::Stmt::Local(l) = s {
                if l.init.is_some() {
                    self.put(s.span().byte_range().end, vars(&l.pat));
                }
            }
        }
    }

    fn function(&mut self, name: String, sig: &syn::Signature, body: &syn::Block) {
        if sig.constness.is_some() {
            return;
        }
        let line = sig.span().start().line;
        let close = body.brace_token.span.close().start().line;
        let mut pre = format!("let __g={L}enter({name:?},{line},{close});");
        for a in &sig.inputs {
            match a {
                syn::FnArg::Receiver(_) => pre += &format!("{L}var(\"self\",&raw const self);"),
                syn::FnArg::Typed(t) => pre += &vars(&t.pat),
            }
        }
        // the frame guard must be declared first so that it is dropped last
        let open = body.brace_token.span.open().byte_range().end;
        self.put(open, pre);
        self.block(body, String::new());
        syn::visit::visit_block(self, body);
    }

    fn fields(f: &syn::Fields, pre: &str) -> (String, String) {
        // (pattern, writer calls)
        let mut pat = String::new();
        let mut w = String::new();
        match f {
            syn::Fields::Named(n) => {
                pat += "{";
                for (i, x) in n.named.iter().enumerate() {
                    let id = x.ident.as_ref().unwrap();
                    pat += &format!("{id}:{pre}{i},");
                    w += &format!("__w.field({:?},{pre}{i});", id.to_string());
                }
                pat += "}";
            }
            syn::Fields::Unnamed(n) => {
                pat += "(";
                for (i, _) in n.unnamed.iter().enumerate() {
                    pat += &format!("{pre}{i},");
                    w += &format!("__w.field(\"{i}\",{pre}{i});");
                }
                pat += ")";
            }
            syn::Fields::Unit => {}
        }
        (pat, w)
    }

    fn look(&mut self, end: usize, id: &syn::Ident, g: &syn::Generics, body: String) {
        let (i, t, w) = g.split_for_impl();
        self.put(
            end,
            format!(
                " impl {} {L}Look for {id} {} {} {{ fn look(&self,__w:&mut {L}W){{ {body} }} }}",
                i.to_token_stream(),
                t.to_token_stream(),
                w.to_token_stream()
            ),
        );
    }
}

fn is_test(attrs: &[syn::Attribute]) -> bool {
    attrs.iter().any(|a| a.path().is_ident("test") || a.path().is_ident("cfg"))
}

impl<'a> Visit<'a> for Inserts {
    fn visit_item_fn(&mut self, f: &'a syn::ItemFn) {
        if !is_test(&f.attrs) {
            self.function(f.sig.ident.to_string(), &f.sig, &f.block);
        }
    }
    fn visit_item_mod(&mut self, m: &'a syn::ItemMod) {
        if !is_test(&m.attrs) {
            syn::visit::visit_item_mod(self, m);
        }
    }
    fn visit_item_impl(&mut self, i: &'a syn::ItemImpl) {
        let ty = match &*i.self_ty {
            syn::Type::Path(p) => p.path.segments.last().map(|s| s.ident.to_string()).unwrap_or_default(),
            _ => String::new(),
        };
        for it in &i.items {
            if let syn::ImplItem::Fn(f) = it {
                self.function(format!("{ty}::{}", f.sig.ident), &f.sig, &f.block);
            }
        }
    }
    fn visit_trait_item_fn(&mut self, _: &'a syn::TraitItemFn) {}
    fn visit_expr_for_loop(&mut self, e: &'a syn::ExprForLoop) {
        self.visit_expr(&e.expr);
        self.block(&e.body, vars(&e.pat));
        syn::visit::visit_block(self, &e.body);
    }
    fn visit_expr_while(&mut self, e: &'a syn::ExprWhile) {
        self.visit_expr(&e.cond);
        let mut v = String::new();
        lets(&e.cond, &mut v);
        self.block(&e.body, v);
        syn::visit::visit_block(self, &e.body);
    }
    fn visit_expr_loop(&mut self, e: &'a syn::ExprLoop) {
        self.block(&e.body, String::new());
        syn::visit::visit_block(self, &e.body);
    }
    fn visit_expr_if(&mut self, e: &'a syn::ExprIf) {
        self.visit_expr(&e.cond);
        let mut v = String::new();
        lets(&e.cond, &mut v);
        self.block(&e.then_branch, v);
        syn::visit::visit_block(self, &e.then_branch);
        if let Some((_, x)) = &e.else_branch {
            self.visit_expr(x);
        }
    }
    fn visit_arm(&mut self, a: &'a syn::Arm) {
        if let syn::Expr::Block(b) = &*a.body {
            self.block(&b.block, vars(&a.pat));
            syn::visit::visit_block(self, &b.block);
        } else {
            self.visit_expr(&a.body);
        }
    }
    fn visit_expr_block(&mut self, b: &'a syn::ExprBlock) {
        self.block(&b.block, String::new());
        syn::visit::visit_block(self, &b.block);
    }
    fn visit_expr_const(&mut self, _: &'a syn::ExprConst) {}
    fn visit_item_const(&mut self, _: &'a syn::ItemConst) {}
    fn visit_item_static(&mut self, _: &'a syn::ItemStatic) {}
    fn visit_expr_unsafe(&mut self, u: &'a syn::ExprUnsafe) {
        self.block(&u.block, String::new());
        syn::visit::visit_block(self, &u.block);
    }
    fn visit_expr_async(&mut self, u: &'a syn::ExprAsync) {
        self.block(&u.block, String::new());
        syn::visit::visit_block(self, &u.block);
    }
    fn visit_item_struct(&mut self, s: &'a syn::ItemStruct) {
        if s.attrs.iter().any(|a| a.to_token_stream().to_string().contains("packed")) {
            return;
        }
        let (p, w) = Self::fields(&s.fields, "__f");
        let id = &s.ident;
        let body = format!("let {id}{p}=self;__w.open(\"s\",\"{id}\");{w}__w.close();");
        self.look(s.span().byte_range().end, id, &s.generics, body);
    }
    fn visit_item_enum(&mut self, e: &'a syn::ItemEnum) {
        let id = &e.ident;
        if e.variants.is_empty() {
            return;
        }
        let mut body = String::from("match self{");
        for v in &e.variants {
            let (p, w) = Self::fields(&v.fields, "__f");
            let n = &v.ident;
            body += &format!("{id}::{n}{p}=>{{__w.open(\"e\",\"{n}\");{w}__w.close();}}");
        }
        body += "}";
        self.look(e.span().byte_range().end, id, &e.generics, body);
    }
}

fn lets(c: &syn::Expr, out: &mut String) {
    match c {
        syn::Expr::Let(l) => *out += &vars(&l.pat),
        syn::Expr::Binary(b) => {
            lets(&b.left, out);
            lets(&b.right, out);
        }
        _ => {}
    }
}

fn main() {
    let a: Vec<String> = std::env::args().collect();
    if a.get(1).is_some_and(|x| x == "prof") {
        match prof::report(&a[2], &a[3], &a[4]) {
            Ok(s) => print!("{s}"),
            Err(e) => { eprintln!("{e}"); std::process::exit(2) }
        }
        return;
    }
    let src = std::fs::read_to_string(&a[1]).expect("read");
    let file = match syn::parse_file(&src) {
        Ok(f) => f,
        Err(e) => {
            eprintln!("{e}");
            std::process::exit(2)
        }
    };
    let mut ins = Inserts { at: vec![], n: 0 };
    if let Some(i) = a.iter().position(|x| x == "--root") {
        let pos = file.items.first().map(|x| x.span().byte_range().start).unwrap_or(0);
        ins.put(pos, format!("#[macro_use] #[path={:?}] mod __lens; ", a[i + 1]));
    }
    ins.visit_file(&file);
    ins.at.sort();
    let mut out = String::with_capacity(src.len() * 2);
    let mut last = 0;
    for (p, _, t) in &ins.at {
        out += &src[last..*p];
        out += t;
        last = *p;
    }
    out += &src[last..];
    std::fs::write(&a[2], out).expect("write");
}
