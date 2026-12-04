/*
 * Mimir irrigation policy language.
 *
 * A policy is a list of rules. Each rule names a condition over the zone's
 * physical state and the actions to propose when it holds. Rules only propose;
 * the decision engine verifies, selects and gates every proposal.
 *
 *   RULE "Half dry, fill it up" WHEN dryness >= 50 % THEN water TO full
 */
grammar Mimir;

policy      : rule_* EOF ;

// Entry point used by the loader: the token stream is split at each RULE
// keyword and every rule is parsed on its own, so one broken rule can never
// swallow or corrupt its neighbours.
singleRule  : rule_ EOF ;

// A rule's name is either a plain word or a title in quotes.
rule_       : RULE ruleName WHEN condition THEN action (COMMA action)* (PRIORITY NUMBER)? ;

ruleName    : ID | STRING ;

// Layered so that precedence is NOT > AND > OR, and so that the AND inside
// "x BETWEEN a AND b" is consumed by the BETWEEN atom, never by the AND layer.
condition   : orCond ;
orCond      : andCond (OR andCond)* ;
andCond     : notCond (AND notCond)* ;
notCond     : NOT notCond                       # notCondition
            | atom                              # atomCondition
            ;
atom        : expr compOp expr                  # compare
            | expr BETWEEN expr AND expr        # between
            | ID EQ ID                          # categoryIs
            | LPAREN condition RPAREN           # groupedCondition
            ;

compOp      : LT | LE | GT | GE | EQEQ | NEQ ;

expr        : MINUS expr                        # negate
            | expr op=(STAR | SLASH) expr       # mulDiv
            | expr op=(PLUS | MINUS) expr       # addSub
            | LPAREN expr RPAREN                # parens
            | NUMBER unit?                      # quantity
            | ID                                # variable
            ;

unit        : MM | PERCENT | HOURS ;

action      : IRRIGATE TO ID                    # irrigateTo
            | IRRIGATE expr                     # irrigateAmount
            | SKIP_KW                           # skipAction
            | FALLBACK                          # fallbackAction
            | ALERT STRING                      # alertAction
            ;

// Keywords come before ID so they win on equal-length matches.
RULE        : 'RULE' ;
WHEN        : 'WHEN' ;
THEN        : 'THEN' ;
AND         : 'AND' ;
OR          : 'OR' ;
NOT         : 'NOT' ;
BETWEEN     : 'BETWEEN' ;
TO          : 'TO' ;
PRIORITY    : 'PRIORITY' ;
IRRIGATE    : 'water' ;
SKIP_KW     : 'hold' ;
FALLBACK    : 'failsafe' ;
ALERT       : 'warn' ;
MM          : 'mm' ;
HOURS       : 'h' ;
PERCENT     : '%' ;

LE          : '<=' ;
GE          : '>=' ;
EQEQ        : '==' ;
NEQ         : '!=' ;
LT          : '<' ;
GT          : '>' ;
EQ          : '=' ;
PLUS        : '+' ;
MINUS       : '-' ;
STAR        : '*' ;
SLASH       : '/' ;
LPAREN      : '(' ;
RPAREN      : ')' ;
COMMA       : ',' ;

NUMBER      : [0-9]+ ('.' [0-9]+)? ;
ID          : [a-z_] [a-z_0-9]* ;
STRING      : '"' ~["\r\n]* '"' ;

COMMENT     : '#' ~[\r\n]* -> skip ;
WS          : [ \t\r\n]+ -> skip ;
